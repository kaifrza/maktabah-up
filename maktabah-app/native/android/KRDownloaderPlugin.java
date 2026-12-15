package ak.maktabah.com;

import android.Manifest;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;
import android.util.Base64;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import androidx.activity.result.ActivityResult;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@CapacitorPlugin(name = "KRDownloader")
public class KRDownloaderPlugin extends Plugin {

    // ------------------------------------------------------------------
    // Open files kept open while the in-app reader is using them
    // ------------------------------------------------------------------
    private static final class OpenFile {
        final ParcelFileDescriptor pfd;
        final FileInputStream in;
        final FileChannel channel;
        final long size;
        byte[] buf;                       // reused by readChunk (synchronized on this OpenFile)

        OpenFile(ParcelFileDescriptor pfd, FileInputStream in, FileChannel channel, long size) {
            this.pfd = pfd;
            this.in = in;
            this.channel = channel;
            this.size = size;
        }

        synchronized void close() {
            buf = null;
            try { channel.close(); } catch (Exception ignored) { }
            try { in.close(); } catch (Exception ignored) { }
            try { pfd.close(); } catch (Exception ignored) { }
        }
    }

    private final Map<Integer, OpenFile> openFiles = new ConcurrentHashMap<>();
    private final AtomicInteger nextHandle = new AtomicInteger(1);

    // ------------------------------------------------------------------
    // "Open with" support: MainActivity stores the incoming PDF here
    // ------------------------------------------------------------------
    private static String pendingUri = null;
    private static String pendingName = null;

    static synchronized void setPendingIntent(Context context, Intent intent) {
        if (intent == null) return;
        if (!Intent.ACTION_VIEW.equals(intent.getAction())) return;
        Uri uri = intent.getData();
        if (uri == null || !isAllowedPdfUri(context, uri)) return;
        pendingUri = uri.toString();
        pendingName = displayName(context, uri);
    }

    private static String displayName(Context context, Uri uri) {
        Cursor c = null;
        try {
            c = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && !c.isNull(i)) return c.getString(i);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        String last = uri.getLastPathSegment();
        return last == null ? "PDF" : last;
    }

    private long querySize(Uri uri) {
        Cursor c = null;
        try {
            c = getContext().getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return -1;
    }

    private DownloadManager manager() {
        return (DownloadManager) getContext().getSystemService(Context.DOWNLOAD_SERVICE);
    }

    private String msg(Throwable e, String fallback) {
        return e.getMessage() != null ? e.getMessage() : fallback;
    }

    // ------------------------------------------------------------------
    // Input checks: the web layer may only download https links and open real PDF files inside allowed roots.
    // ------------------------------------------------------------------
    static boolean isSafeDownloadUrl(String url) {
        try {
            Uri u = Uri.parse(url);
            String host = u.getHost();
            return "https".equalsIgnoreCase(u.getScheme()) && host != null && !host.isEmpty() && u.getUserInfo() == null;
        } catch (Exception e) {
            return false;
        }
    }

    /** One plain file name ending in .pdf: no folders, no hidden/".." names, no control characters. */
    static String safeFileName(String raw) {
        String s = raw == null ? "" : raw;
        s = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (s.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) s = s.substring(0, s.length() - 4);
        while (s.startsWith(".")) s = s.substring(1).trim();
        if (s.length() > 176) s = s.substring(0, 176);
        s = s.replaceAll("[. ]+$", "");
        return (s.isEmpty() ? "Maktabah Book" : s) + ".pdf";
    }

    /** Checks that a canonical file path sits inside shared external storage or this app's own sandbox. */
    static boolean isInsideAllowedRoot(Context ctx, File canonical) {
        try {
            String p = canonical.getPath();
            if (ctx != null) {
                File filesDir = ctx.getApplicationContext().getFilesDir();
                File cacheDir = ctx.getApplicationContext().getCacheDir();
                if (filesDir != null && p.startsWith(filesDir.getCanonicalPath() + File.separator)) return true;
                if (cacheDir != null && p.startsWith(cacheDir.getCanonicalPath() + File.separator)) return true;
            }
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null && p.startsWith(ext.getCanonicalPath() + File.separator)) return true;
            return p.startsWith("/storage/") || p.startsWith("/sdcard/") || p.startsWith("/mnt/media_rw/");
        } catch (Exception e) {
            return false;
        }
    }

    /** A real PDF in an allowed directory: regular file, name ends in .pdf, and "%PDF-" appears in the first KB. */
    static boolean isPdfFile(Context ctx, File f) {
        if (f == null) return false;
        try {
            File c = f.getCanonicalFile();
            if (!c.isFile() || !c.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) return false;
            if (!isInsideAllowedRoot(ctx, c)) return false;
            try (FileInputStream in = new FileInputStream(c)) {
                byte[] head = new byte[1024];
                int n = in.read(head);
                for (int i = 0; i + 4 < n; i++) {
                    if (head[i] == '%' && head[i + 1] == 'P' && head[i + 2] == 'D' && head[i + 3] == 'F' && head[i + 4] == '-') return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** content:// is handed over by the system; file:// only when it points at a real PDF inside an allowed root. */
    static boolean isAllowedPdfUri(Context ctx, Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if ("content".equalsIgnoreCase(scheme)) return true;
        if ("file".equalsIgnoreCase(scheme) && uri.getPath() != null) return isPdfFile(ctx, new File(uri.getPath()));
        return false;
    }

    // ------------------------------------------------------------------
    // Downloading (Android DownloadManager -> public Downloads folder)
    // ------------------------------------------------------------------
    @PluginMethod
    public void start(PluginCall call) {
        String url = call.getString("url");
        String filename = call.getString("filename", "book.pdf");
        String title = call.getString("title", filename);
        if (url == null || url.isEmpty()) {
            call.reject("url is required");
            return;
        }
        if (!isSafeDownloadUrl(url)) {
            call.reject("Only https downloads are allowed");
            return;
        }
        filename = safeFileName(filename);
        if (!call.getBoolean("system", false)) {
            try {
                JSObject ret = new JSObject();
                ret.put("id", KRDownloadEngine.start(getContext(), url, filename));
                ret.put("resumable", true);
                call.resolve(ret);
            } catch (Exception e) {
                call.reject(msg(e, "Could not start download"));
            }
            return;
        }
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setTitle(title);
            request.setDescription("Maktabah");
            request.setMimeType("application/pdf");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
            long id = manager().enqueue(request);
            JSObject ret = new JSObject();
            ret.put("id", id);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject(msg(e, "Could not start download"));
        }
    }

    @PluginMethod
    public void status(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        if (KRDownloadEngine.isOwn(id)) {
            JSObject ret = new JSObject();
            KRDownloadEngine.Job j = KRDownloadEngine.get(getContext(), id);
            if (j == null) {
                ret.put("found", false);
            } else {
                ret.put("found", true);
                ret.put("status", j.status);
                ret.put("downloaded", j.downloaded);
                ret.put("total", j.total);
                ret.put("reason", j.reason);
                ret.put("mime", j.mime);
                ret.put("uri", j.uri);
            }
            call.resolve(ret);
            return;
        }
        Cursor c = null;
        try {
            JSObject ret = new JSObject();
            c = manager().query(new DownloadManager.Query().setFilterById(id));
            if (c != null && c.moveToFirst()) {
                ret.put("found", true);
                ret.put("status", c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)));
                ret.put("downloaded", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)));
                ret.put("total", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)));
                ret.put("reason", c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)));
                int mimeCol = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE);
                String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                ret.put("mime", mime == null ? "" : mime);
                String uri = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
                ret.put("uri", uri == null ? "" : uri);
            } else {
                ret.put("found", false);
            }
            call.resolve(ret);
        } catch (Exception e) {
            call.reject(msg(e, "Could not read download status"));
        } finally {
            if (c != null) c.close();
        }
    }

    /** Saves a small JSON/text file (the app backup) into the Downloads folder. */
    @PluginMethod
    public void saveTextFile(PluginCall call) {
        final String name = call.getString("name", "maktabah-backup.json");
        final String text = call.getString("text", "");
        if (text == null || text.isEmpty() || text.length() > 25 * 1024 * 1024) {
            call.reject("Nothing to save");
            return;
        }
        new Thread(() -> {
            try {
                String saved = KRDownloadEngine.saveText(getContext(), name, text, "application/json");
                JSObject ret = new JSObject();
                ret.put("name", saved);
                call.resolve(ret);
            } catch (Throwable e) {
                call.reject(msg(e, "Could not save the file"));
            }
        }).start();
    }

    @PluginMethod
    public void pause(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        JSObject ret = new JSObject();
        ret.put("ok", KRDownloadEngine.isOwn(id) && KRDownloadEngine.pause(getContext(), id));
        call.resolve(ret);
    }

    @PluginMethod
    public void resume(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        JSObject ret = new JSObject();
        ret.put("ok", KRDownloadEngine.isOwn(id) && KRDownloadEngine.resume(getContext(), id));
        call.resolve(ret);
    }

    @PluginMethod
    public void cancel(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        if (KRDownloadEngine.isOwn(id)) {
            KRDownloadEngine.cancel(getContext(), id);
            call.resolve();
            return;
        }
        try {
            manager().remove(id);
            call.resolve();
        } catch (Exception e) {
            call.reject(msg(e, "Could not cancel download"));
        }
    }

    // ------------------------------------------------------------------
    // Reading a file straight from storage (no copy is made)
    // ------------------------------------------------------------------
    @PluginMethod
    public void openFile(PluginCall call) {
        ParcelFileDescriptor pfd = null;
        boolean stored = false;
        try {
            JSObject data = call.getData();
            String uriStr = data.optString("uri", "");
            String pathStr = data.optString("path", "");
            if (pathStr != null && !pathStr.isEmpty()) {
                File f = new File(pathStr);
                if (!isPdfFile(getContext(), f)) {
                    call.reject("Not a PDF file");
                    return;
                }
                pfd = ParcelFileDescriptor.open(f.getCanonicalFile(), ParcelFileDescriptor.MODE_READ_ONLY);
            } else if (uriStr != null && !uriStr.isEmpty()) {
                if (!isAllowedPdfUri(getContext(), Uri.parse(uriStr))) {
                    call.reject("Not a PDF file");
                    return;
                }
                pfd = getContext().getContentResolver().openFileDescriptor(Uri.parse(uriStr), "r");
            } else {
                long id = data.optLong("id", -1);
                pfd = openDownloadedPfd(id);
            }
            if (pfd == null) {
                call.reject("Cannot open file");
                return;
            }
            long size = pfd.getStatSize();
            if (size <= 0 && uriStr != null && !uriStr.isEmpty()) {
                size = querySize(Uri.parse(uriStr));
            }
            if (size <= 0) {
                pfd.close();
                call.reject("File size is unknown");
                return;
            }
            FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
            FileChannel channel = in.getChannel();
            int handle = nextHandle.getAndIncrement();
            openFiles.put(handle, new OpenFile(pfd, in, channel, size));
            stored = true;
            JSObject ret = new JSObject();
            ret.put("handle", handle);
            ret.put("size", size);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("openFile failed: " + msg(e, "unknown error"));
        } finally {
            if (!stored && pfd != null) { try { pfd.close(); } catch (Exception ignored) { } }
        }
    }

    @PluginMethod
    public void readChunk(PluginCall call) {
        try {
            JSObject data = call.getData();
            int handle = data.optInt("handle", -1);
            long offset = data.optLong("offset", 0);
            int length = data.optInt("length", 0);
            OpenFile f = openFiles.get(handle);
            if (f == null) {
                call.reject("File is not open");
                return;
            }
            JSObject ret = new JSObject();
            if (length <= 0 || offset < 0 || offset >= f.size) {
                ret.put("data", "");
                ret.put("bytes", 0);
                call.resolve(ret);
                return;
            }
            if (length > 1048576) length = 1048576;
            if (offset + length > f.size) length = (int) (f.size - offset);
            int total = 0;
            String encoded;
            synchronized (f) {
                if (f.buf == null || f.buf.length < length) f.buf = new byte[length];
                ByteBuffer buf = ByteBuffer.wrap(f.buf, 0, length);
                while (total < length) {
                    int n = f.channel.read(buf, offset + total);
                    if (n < 0) break;
                    total += n;
                }
                encoded = Base64.encodeToString(f.buf, 0, total, Base64.NO_WRAP);
            }
            ret.put("data", encoded);
            ret.put("bytes", total);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("readChunk failed: " + msg(e, "unknown error"));
        }
    }

    /** WebView / activity is going away: nothing on the JS side can close these any more. */
    @Override
    protected void handleOnDestroy() {
        List<OpenFile> left = new ArrayList<>(openFiles.values());
        openFiles.clear();
        for (OpenFile f : left) { try { f.close(); } catch (Throwable ignored) { } }
        try { thumbExecutor.shutdownNow(); } catch (Throwable ignored) { }
        super.handleOnDestroy();
    }

    @PluginMethod
    public void closeFile(PluginCall call) {
        int handle = call.getData().optInt("handle", -1);
        OpenFile f = openFiles.remove(handle);
        if (f != null) f.close();
        call.resolve();
    }

    @PluginMethod
    public void fileInfo(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        JSObject ret = new JSObject();
        ret.put("exists", false);
        ParcelFileDescriptor pfd = null;
        try {
            pfd = openDownloadedPfd(id);
            if (pfd != null) {
                ret.put("exists", true);
                ret.put("size", pfd.getStatSize());
                if (call.getData().optBoolean("pages", false)) {      // page count, asked for once per book
                    PdfRenderer pr = null;
                    try {
                        pr = new PdfRenderer(pfd);
                        ret.put("pages", pr.getPageCount());
                    } catch (Throwable ignored) {
                    } finally {
                        try { if (pr != null) pr.close(); } catch (Exception ignored) { }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (pfd != null) {
                try { pfd.close(); } catch (Exception ignored) { }
            }
        }
        call.resolve(ret);
    }

    @PluginMethod
    public void deleteDownload(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        try {
            if (KRDownloadEngine.isOwn(id)) KRDownloadEngine.delete(getContext(), id);
            else manager().remove(id);
            call.resolve();
        } catch (Exception e) {
            call.reject(msg(e, "Could not delete file"));
        }
    }

    // ------------------------------------------------------------------
    // "Open with" hand-over to the web layer
    // ------------------------------------------------------------------
    @PluginMethod
    public void getPendingOpen(PluginCall call) {
        JSObject ret = new JSObject();
        synchronized (KRDownloaderPlugin.class) {
            if (pendingUri != null) {
                ret.put("uri", pendingUri);
                ret.put("name", pendingName == null ? "" : pendingName);
                pendingUri = null;
                pendingName = null;
            }
        }
        call.resolve(ret);
    }

    // ------------------------------------------------------------------
    // Storage access (needed to list every PDF on the phone)
    // ------------------------------------------------------------------
    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return ContextCompat.checkSelfPermission(getContext(), Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    @PluginMethod
    public void checkStorageAccess(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("granted", hasStorageAccess());
        ret.put("sdk", Build.VERSION.SDK_INT);
        call.resolve(ret);
    }

    @PluginMethod
    public void requestStorageAccess(PluginCall call) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getContext().getPackageName()));
                try {
                    getActivity().startActivity(intent);
                } catch (Exception e) {
                    getActivity().startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                }
            } else {
                ActivityCompat.requestPermissions(getActivity(),
                        new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 7301);
            }
            call.resolve();
        } catch (Exception e) {
            call.reject(msg(e, "Could not request storage access"));
        }
    }

    // ------------------------------------------------------------------
    // Find every PDF on the phone's main storage
    // ------------------------------------------------------------------
    private final List<PluginCall> scanWaiters = new ArrayList<>();

    @PluginMethod
    public void scanPdfs(final PluginCall call) {
        synchronized (scanWaiters) {
            scanWaiters.add(call);
            if (scanWaiters.size() > 1) return;       // a scan is already running: this call gets its result
        }
        new Thread(() -> {
            JSObject done = null;
            String failure = null;
            try {
                if (!hasStorageAccess()) {
                    failure = "Storage access not granted";
                    return;
                }
                final int limit = 5000;
                int count = 0;
                File rootDir = Environment.getExternalStorageDirectory();
                String root = rootDir.getAbsolutePath();
                String skipData = root + "/Android/data";
                String skipObb = root + "/Android/obb";
                JSArray files = new JSArray();
                ArrayDeque<File> stack = new ArrayDeque<>();
                Set<String> seen = new HashSet<>();          // a folder reached twice (symlink loop) is read once
                stack.push(rootDir);
                while (!stack.isEmpty() && count < limit) {
                    File dir = stack.pop();
                    try { if (!seen.add(dir.getCanonicalPath())) continue; } catch (Exception e) { continue; }
                    File[] children = dir.listFiles();
                    if (children == null) continue;
                    for (File f : children) {
                        String name = f.getName();
                        if (name.startsWith(".")) continue;
                        if (f.isDirectory()) {
                            String path = f.getAbsolutePath();
                            if (path.equals(skipData) || path.equals(skipObb)) continue;
                            stack.push(f);
                        } else if (name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                            long len = f.length();
                            if (len <= 0) continue;
                            JSObject o = new JSObject();
                            o.put("path", f.getAbsolutePath());
                            o.put("name", name);
                            o.put("size", len);
                            o.put("modified", f.lastModified());
                            files.put(o);
                            count++;
                            if (count >= limit) break;
                        }
                    }
                }
                JSObject ret = new JSObject();
                ret.put("files", files);
                ret.put("truncated", count >= limit);
                done = ret;
            } catch (Throwable e) {
                failure = "scan failed: " + (e.getMessage() != null ? e.getMessage() : "error");
            } finally {
                List<PluginCall> waiting;
                synchronized (scanWaiters) { waiting = new ArrayList<>(scanWaiters); scanWaiters.clear(); }
                for (PluginCall c : waiting) {
                    try {
                        if (done != null) c.resolve(done); else c.reject(failure != null ? failure : "scan failed");
                    } catch (Throwable ignored) { }
                }
            }
        }).start();
    }

    // ------------------------------------------------------------------
    // First-page thumbnails (small JPEGs cached in the app's cache folder)
    // ------------------------------------------------------------------
    private final ExecutorService thumbExecutor = Executors.newSingleThreadExecutor();

    private static byte[] readAll(File f) throws java.io.IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static String md5Hex(String v) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(v.getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(Locale.ROOT, "%02x", x));
            return b.toString();
        } catch (Exception e) {
            return Integer.toHexString(v.hashCode()) + "_" + v.length();
        }
    }

    private boolean thumbsTrimmed = false;
    /** Thumbnails are never needed twice for a replaced file: keep the newest ~300, once per app run. */
    private void trimThumbsOnce(File dir) {
        if (thumbsTrimmed) return;
        thumbsTrimmed = true;
        try {
            File[] all = dir.listFiles();
            if (all == null || all.length <= 600) return;
            Arrays.sort(all, new Comparator<File>() {
                @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
            });
            for (int i = 400; i < all.length; i++) { try { all[i].delete(); } catch (Throwable ignored) { } }
        } catch (Throwable ignored) { }
    }

    private static void writePages(File f, int n) {
        if (n < 1) return;
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(String.valueOf(n).getBytes());
        } catch (Exception ignored) {
        }
    }

    @PluginMethod
    public void thumbnail(final PluginCall call) {
        final JSObject data = call.getData();
        thumbExecutor.execute(() -> {
            ParcelFileDescriptor pfd = null;
            PdfRenderer renderer = null;
            PdfRenderer.Page page = null;
            try {
                String path = data.optString("path", "");
                String key = data.optString("key", path);
                int width = Math.max(40, Math.min(1200, data.optInt("width", 240)));
                long did = data.optLong("id", -1);
                if (path.isEmpty() && did >= 0) {
                    // a book downloaded by the app: try direct file first, else fall back to MediaStore PFD
                    File df = downloadedFile(did);
                    if (df != null) path = df.getAbsolutePath();
                }
                if (key.isEmpty()) key = !path.isEmpty() ? path : (did >= 0 ? "dl_" + did : "");
                if (path.isEmpty() && did < 0) {
                    call.reject("path or id is required");
                    return;
                }
                File dir = new File(getContext().getCacheDir(), "thumbs");
                if (!dir.exists()) dir.mkdirs();
                trimThumbsOnce(dir);
                File canonFile = null;
                String cacheSeed;
                if (!path.isEmpty()) {
                    File srcFile = new File(path);
                    if (!isPdfFile(getContext(), srcFile)) {
                        call.reject("not a pdf");
                        return;
                    }
                    canonFile = srcFile.getCanonicalFile();
                    cacheSeed = key + "|" + canonFile.length() + "|" + canonFile.lastModified();
                } else {
                    // Scoped Storage (Android 10+): open via MediaStore / DownloadManager ParcelFileDescriptor
                    pfd = openDownloadedPfd(did);
                    if (pfd == null) {
                        call.reject("download file unavailable");
                        return;
                    }
                    cacheSeed = key + "|dl|" + did + "|" + pfd.getStatSize();
                }
                // the name changes when the PDF is replaced, so an old thumbnail is never shown for a new file
                File cached = new File(dir, md5Hex(cacheSeed) + ".jpg");
                byte[] jpg;
                File pgFile = new File(dir, cached.getName() + ".pg");
                int pageCount = 0;
                try {
                    if (pgFile.exists()) pageCount = Integer.parseInt(new String(readAll(pgFile)).trim());
                } catch (Throwable ignored) { }
                if (cached.exists() && cached.length() > 0) {
                    jpg = readAll(cached);
                    if (pageCount < 1) {            // thumbnail made by an older version: read the page count once
                        try {
                            if (pfd == null && canonFile != null) {
                                pfd = ParcelFileDescriptor.open(canonFile, ParcelFileDescriptor.MODE_READ_ONLY);
                            }
                            if (pfd != null) {
                                renderer = new PdfRenderer(pfd);
                                pageCount = renderer.getPageCount();
                                writePages(pgFile, pageCount);
                            }
                        } catch (Throwable ignored) { }
                    }
                } else {
                    if (pfd == null && canonFile != null) {
                        pfd = ParcelFileDescriptor.open(canonFile, ParcelFileDescriptor.MODE_READ_ONLY);
                    }
                    if (pfd == null) {
                        call.reject("unable to open pdf");
                        return;
                    }
                    renderer = new PdfRenderer(pfd);
                    if (renderer.getPageCount() < 1) {
                        call.reject("empty pdf");
                        return;
                    }
                    pageCount = renderer.getPageCount();
                    writePages(pgFile, pageCount);
                    page = renderer.openPage(0);
                    int pw = Math.max(1, page.getWidth());
                    int h = Math.max(1, Math.min(width * 2,
                            Math.round((float) page.getHeight() * width / pw)));
                    Bitmap bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 72, out);
                    bmp.recycle();
                    jpg = out.toByteArray();
                    try (FileOutputStream fos = new FileOutputStream(cached)) {
                        fos.write(jpg);
                    } catch (Exception ignored) {
                    }
                }
                JSObject ret = new JSObject();
                ret.put("data", "data:image/jpeg;base64," + Base64.encodeToString(jpg, Base64.NO_WRAP));
                if (pageCount > 0) ret.put("pages", pageCount);
                call.resolve(ret);
            } catch (Throwable e) {
                call.reject("thumbnail failed: " + (e.getMessage() != null ? e.getMessage() : "error"));
            } finally {
                try { if (page != null) page.close(); } catch (Exception ignored) { }
                try { if (renderer != null) renderer.close(); } catch (Exception ignored) { }
                try { if (pfd != null) pfd.close(); } catch (Exception ignored) { }
            }
        });
    }

    // ------------------------------------------------------------------
    // Reader comfort: keep the screen awake / hide system bars while reading
    // ------------------------------------------------------------------
    @PluginMethod
    public void setKeepScreenOn(final PluginCall call) {
        final boolean on = call.getData().optBoolean("on", false);
        if (getActivity() == null) {
            call.resolve();
            return;
        }
        getActivity().runOnUiThread(() -> {
            try {
                Window w = getActivity().getWindow();
                if (on) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                call.resolve();
            } catch (Exception e) {
                call.reject(msg(e, "Could not change screen setting"));
            }
        });
    }

    /** Haptics. kind: tick | light | confirm | reject | heavy.
     *  1) Drives the vibration motor directly (needs the VIBRATE permission, which ci/optimize-web.py adds to the manifest).
     *     This works on every phone that has a motor, whatever the "touch feedback" setting says.
     *  2) Fallback: the view's own haptic feedback (depends on the phone's touch-feedback setting).
     *  Answers {via, permission, motor, sdk} so the app's "Test vibration" button can say exactly what happened. */
    @PluginMethod
    public void haptic(final PluginCall call) {
        final String kind = call.getString("kind", "tick");
        final boolean reject = "reject".equals(kind);
        // User's strength setting (More > Vibration): dur scales the buzz length, amp the motor strength.
        final Float durArg = call.getFloat("dur", 1f);
        final Float ampArg = call.getFloat("amp", 1f);
        final float durMul = durArg == null ? 1f : Math.max(0.5f, Math.min(durArg, 5f));
        final float ampMul = ampArg == null ? 1f : Math.max(0.5f, Math.min(ampArg, 2f));
        final int sdk = Build.VERSION.SDK_INT;
        boolean permission = false;
        boolean motor = false;
        String via = "none";
        try {
            final android.content.Context ctx = getContext();
            permission = ctx.checkSelfPermission("android.permission.VIBRATE")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
            final android.os.Vibrator vib =
                    (android.os.Vibrator) ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE);
            motor = vib != null && vib.hasVibrator();
            if (permission && motor) {
                int ms;
                int amp;
                switch (kind) {
                    case "light":   ms = 32; amp = 180; break;
                    case "confirm": ms = 42; amp = 210; break;
                    case "heavy":   ms = 60; amp = 255; break;
                    default:        ms = 25; amp = 150; break;
                }
                ms = Math.min(130, Math.round(ms * durMul));
                amp = Math.max(1, Math.min(255, Math.round(amp * ampMul)));
                if (sdk >= 26) {
                    final android.os.VibrationEffect effect = reject
                            ? android.os.VibrationEffect.createWaveform(new long[]{0, Math.min(130, Math.round(30 * durMul)), 50, Math.min(130, Math.round(30 * durMul))}, -1)
                            : android.os.VibrationEffect.createOneShot(ms,
                                    vib.hasAmplitudeControl() ? amp : android.os.VibrationEffect.DEFAULT_AMPLITUDE);
                    vib.vibrate(effect);
                } else if (reject) {
                    vib.vibrate(new long[]{0, 22, 45, 22}, -1);
                } else {
                    vib.vibrate(ms);
                }
                via = "vibrator";
            }
        } catch (Throwable ignored) {
            via = "none";
        }
        if (!"vibrator".equals(via) && getActivity() != null) {
            final boolean api30 = sdk >= 30;
            final int c;
            switch (kind) {
                case "confirm": c = api30 ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.LONG_PRESS; break;
                case "reject":  c = api30 ? android.view.HapticFeedbackConstants.REJECT : android.view.HapticFeedbackConstants.LONG_PRESS; break;
                case "heavy":   c = android.view.HapticFeedbackConstants.LONG_PRESS; break;
                case "light":   c = android.view.HapticFeedbackConstants.VIRTUAL_KEY; break;
                default:        c = android.view.HapticFeedbackConstants.CLOCK_TICK; break;
            }
            getActivity().runOnUiThread(() -> {
                try {
                    getActivity().getWindow().getDecorView().performHapticFeedback(c);
                } catch (Throwable ignored) { }
            });
            via = "view";
        }
        final JSObject out = new JSObject();
        out.put("via", via);
        out.put("permission", permission);
        out.put("motor", motor);
        out.put("sdk", sdk);
        call.resolve(out);
    }

    @PluginMethod
    public void setImmersive(final PluginCall call) {
        final boolean on = call.getData().optBoolean("on", false);
        if (getActivity() == null) {
            call.resolve();
            return;
        }
        getActivity().runOnUiThread(() -> {
            try {
                Window w = getActivity().getWindow();
                WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
                MainActivity.immersive = on;
                if (c != null) {
                    if (on) {
                        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                        c.hide(WindowInsetsCompat.Type.systemBars());
                    } else {
                        c.show(WindowInsetsCompat.Type.systemBars());
                        MainActivity.landscapeBars(getActivity());
                    }
                }
                call.resolve();
            } catch (Exception e) {
                call.reject(msg(e, "Could not change system bars"));
            }
        });
    }

    // ------------------------------------------------------------------
    // Theme sync: colour the window + status/navigation bars like the app background
    // ------------------------------------------------------------------
    @PluginMethod
    public void setSystemBars(final PluginCall call) {
        final String hex = call.getData().optString("color", "#faf7f1");
        final boolean light = call.getData().optBoolean("light", true);
        if (getActivity() == null) {
            call.resolve();
            return;
        }
        getActivity().runOnUiThread(() -> {
            try {
                MainActivity.applySystemBars(getActivity(), Color.parseColor(hex), light);
                call.resolve();
            } catch (Exception e) {
                call.reject(msg(e, "Could not change system bar colours"));
            }
        });
    }

    // ------------------------------------------------------------------
    // Native MuPDF reader (MuReaderActivity)
    // ------------------------------------------------------------------
    @SuppressWarnings("deprecation")
    private ParcelFileDescriptor openDownloadedPfd(long id) throws Exception {
        if (KRDownloadEngine.isOwn(id)) return KRDownloadEngine.open(getContext(), id);
        return manager().openDownloadedFile(id);
    }

    private File downloadedFile(long id) {
        if (KRDownloadEngine.isOwn(id)) return KRDownloadEngine.publicFile(getContext(), id);
        Cursor c = null;
        try {
            c = manager().query(new DownloadManager.Query().setFilterById(id));
            if (c != null && c.moveToFirst()
                    && c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL) {
                String p = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_FILENAME));
                if (p != null && !p.isEmpty()) {
                    File f = new File(p);
                    if (f.isFile() && f.length() > 0) {
                        try (FileInputStream probe = new FileInputStream(f)) {
                            if (probe.read() >= 0) return f;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private File resolveReadableFile(JSObject data) throws Exception {
        String path = data.optString("path", "");
        if (path != null && !path.isEmpty()) {
            File f = new File(path);
            if (!isPdfFile(getContext(), f)) throw new java.io.FileNotFoundException("Not a PDF file");
            return f.getCanonicalFile();
        }
        String uriStr = data.optString("uri", "");
        if (uriStr == null || uriStr.isEmpty()) {
            File direct = downloadedFile(data.optLong("id", -1));
            if (direct != null) return direct;
        }
        ParcelFileDescriptor pfd;
        String key;
        if (uriStr != null && !uriStr.isEmpty()) {
            if (!isAllowedPdfUri(getContext(), Uri.parse(uriStr))) throw new java.io.FileNotFoundException("Not a PDF file");
            pfd = getContext().getContentResolver().openFileDescriptor(Uri.parse(uriStr), "r");
            key = "u" + Integer.toHexString(uriStr.hashCode());
        } else {
            long id = data.optLong("id", -1);
            pfd = openDownloadedPfd(id);
            key = "d" + id;
        }
        if (pfd == null) throw new Exception("Cannot open file");
        try {
            long size = pfd.getStatSize();
            File dir = new File(getContext().getCacheDir(), "mu");
            dir.mkdirs();
            File out = new File(dir, key + ".pdf");
            if (out.exists() && size > 0 && out.length() == size) {
                out.setLastModified(System.currentTimeMillis());
                return out;
            }
            try (FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
                 FileOutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            pruneMuCache(dir, out);
            return out;
        } finally {
            try { pfd.close(); } catch (Exception ignored) { }
        }
    }

    /** Keeps the copy cache (files that had to be copied out of content:// or downloads) under ~300 MB. */
    private static void pruneMuCache(File dir, File keep) {
        try {
            File[] all = dir.listFiles();
            if (all == null) return;
            long total = 0;
            for (File f : all) total += f.length();
            java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (File f : all) {
                if (total <= 300L * 1024 * 1024) break;
                if (f.equals(keep)) continue;
                total -= f.length();
                f.delete();
            }
        } catch (Throwable ignored) { }
    }

    @PluginMethod
    public void openMuReader(final PluginCall call) {
        final Class<?> cls;
        try {
            cls = Class.forName("ak.maktabah.com.MuReaderActivity");
        } catch (Throwable t) {
            call.unavailable("MuPDF reader not included in this build");
            return;
        }
        new Thread(() -> {
            try {
                JSObject data = call.getData();
                File f = resolveReadableFile(data);
                final Intent i = new Intent(getContext(), cls);
                i.putExtra("path", f.getAbsolutePath());
                i.putExtra("title", data.optString("title", "PDF"));
                i.putExtra("key", data.optString("key", ""));
                i.putExtra("lang", data.optString("lang", "ur"));
                i.putExtra("page", data.optInt("page", 1));
                i.putExtra("frac", (float) data.optDouble("frac", 0));
                i.putExtra("theme", data.optString("theme", "paper"));
                i.putExtra("dim", (float) data.optDouble("dim", 0));
                i.putExtra("keepAwake", data.optBoolean("keepAwake", false));
                i.putExtra("autoHide", data.optBoolean("autoHide", true));
                org.json.JSONArray ma = data.optJSONArray("marks");
                if (ma != null) {
                    int[] marks = new int[ma.length()];
                    for (int k = 0; k < marks.length; k++) marks[k] = ma.optInt(k, 0);
                    i.putExtra("marks", marks);
                }
                org.json.JSONArray ha = data.optJSONArray("highlights");
                if (ha != null) {
                    String hj = ha.toString();
                    if (hj.length() < 100000) i.putExtra("highlights", hj);
                    else {
                        File hf = new File(getContext().getCacheDir(), "mu_hl_in.json");
                        try (java.io.FileOutputStream fo = new java.io.FileOutputStream(hf)) {
                            fo.write(hj.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            i.putExtra("highlightsFile", hf.getAbsolutePath());
                        } catch (Throwable e) { i.putExtra("highlights", hj); }
                    }
                }
                if (getActivity() == null) { call.reject("No activity"); return; }
                getActivity().runOnUiThread(() -> {
                    try { startActivityForResult(call, i, "muReaderResult"); }
                    catch (Throwable e) { call.reject("Could not start reader: " + msg(e, "error")); }
                });
            } catch (Throwable e) {
                call.reject("openMuReader failed: " + msg(e, "unknown error"));
            }
        }).start();
    }

    // MULTI-BEGIN
    // ------------------------------------------------------------------
    // Multi-window reader (MuMultiActivity)
    // ------------------------------------------------------------------
    @PluginMethod
    public void setMultiCatalog(final PluginCall call) {
        final String json = call.getData().toString();
        new Thread(() -> {
            MuMultiStore.writeCatalog(getContext(), json);
            KRMultiWidget.refresh(getContext());
            call.resolve();
        }).start();
    }

    @PluginMethod
    public void openMultiReader(final PluginCall call) {
        final Class<?> cls;
        try {
            cls = Class.forName("ak.maktabah.com.MuMultiActivity");
        } catch (Throwable t) {
            call.unavailable("Multi window not included in this build");
            return;
        }
        new Thread(() -> {
            try {
                JSObject data = call.getData();
                String start = data.optString("start", "resume");
                final Intent i = new Intent(getContext(), cls);
                i.putExtra("start", start);
                if ("add".equals(start)) {
                    File f = resolveReadableFile(data);
                    i.putExtra("addPath", f.getAbsolutePath());
                    i.putExtra("addTitle", data.optString("title", "PDF"));
                    i.putExtra("addKey", data.optString("key", ""));
                    i.putExtra("addPage", data.optInt("page", 1));
                    i.putExtra("addFrac", (float) data.optDouble("frac", 0));
                } else if ("open".equals(start)) {
                    org.json.JSONArray ka = data.optJSONArray("keys");
                    int kn = ka == null ? 0 : ka.length();
                    String[] ks = new String[kn];
                    for (int q = 0; q < kn; q++) ks[q] = ka.optString(q, "");
                    i.putExtra("openKeys", ks);
                }
                if (getActivity() == null) { call.reject("No activity"); return; }
                getActivity().runOnUiThread(() -> {
                    try { getActivity().startActivity(i); call.resolve(); }
                    catch (Throwable e) { call.reject("Could not start multi window: " + msg(e, "error")); }
                });
            } catch (Throwable e) {
                call.reject("openMultiReader failed: " + msg(e, "unknown error"));
            }
        }).start();
    }

    @PluginMethod
    public void takeMultiProgress(PluginCall call) {
        JSObject ret = new JSObject();
        try { ret.put("progress", new JSObject(MuMultiStore.takeProgress(getContext()).toString())); } catch (Throwable ignored) { }
        try {
            org.json.JSONObject an = MuMultiStore.takeAnnots(getContext());
            org.json.JSONObject out = new org.json.JSONObject();
            java.util.Iterator<String> it = an.keys();
            while (it.hasNext()) {
                String k = it.next();
                org.json.JSONObject v = an.optJSONObject(k);
                if (v == null) continue;
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("m", v.optJSONArray("m") == null ? new org.json.JSONArray() : v.optJSONArray("m"));
                String h = v.optString("h", "[]");
                try { o.put("h", new org.json.JSONArray(h)); } catch (Throwable e) { o.put("h", new org.json.JSONArray()); }
                out.put(k, o);
            }
            ret.put("annots", new JSObject(out.toString()));
        } catch (Throwable ignored) { }
        try { ret.put("goLibrary", MuMultiStore.takeGoLibrary(getContext())); } catch (Throwable ignored) { }
        try {
            org.json.JSONObject ui = MuMultiStore.takeUi(getContext());
            if (ui != null) ret.put("ui", new JSObject(ui.toString()));
        } catch (Throwable ignored) { }
        call.resolve(ret);
    }

    @PluginMethod
    public void setMultiAnnots(final PluginCall call) {
        final org.json.JSONObject data = call.getData();
        new Thread(() -> {
            try {
                org.json.JSONArray items = data.optJSONArray("items");
                if (items != null) for (int i = 0; i < items.length(); i++) {
                    org.json.JSONObject o = items.optJSONObject(i);
                    if (o == null) continue;
                    org.json.JSONArray h = o.optJSONArray("h");
                    MuMultiStore.putAnnots(getContext(), o.optString("k", ""), o.optJSONArray("m"), h == null ? "[]" : h.toString(), true);
                }
            } catch (Throwable ignored) { }
            call.resolve();
        }).start();
    }

    @PluginMethod
    public void getMultiSession(PluginCall call) {
        JSObject ret = new JSObject();
        JSArray titles = new JSArray();
        try {
            org.json.JSONArray a = MuMultiStore.session(getContext()).optJSONArray("panes");
            if (a != null) for (int k = 0; k < a.length(); k++) {
                org.json.JSONObject o = a.optJSONObject(k);
                if (o != null) titles.put(o.optString("title", "PDF"));
            }
        } catch (Throwable ignored) { }
        ret.put("titles", titles);
        call.resolve(ret);
    }

    // MULTI-END

    @PluginMethod
    public void takeReaderPositions(PluginCall call) {
        JSObject ret = new JSObject();
        try { ret.put("positions", new JSObject(MuPos.take(getContext()).toString())); } catch (Throwable ignored) { }
        call.resolve(ret);
    }

    @PluginMethod
    public void dropInkBackup(PluginCall call) {
        try {
            File f = new File(call.getString("file", ""));
            File dir = getContext().getFilesDir();
            if (f.getName().startsWith("mu_ink_") && f.getName().endsWith(".json") && dir.equals(f.getParentFile())) f.delete();
        } catch (Throwable ignored) { }
        call.resolve();
    }

    @ActivityCallback
    private void muReaderResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        Intent d = result != null ? result.getData() : null;
        if (d != null && d.hasExtra("error")) {
            call.reject("MuPDF: " + d.getStringExtra("error"));
            return;
        }
        JSObject ret = new JSObject();
        if (d != null) {
            ret.put("page", d.getIntExtra("page", 0));
            ret.put("frac", d.getFloatExtra("frac", 0f));
            ret.put("total", d.getIntExtra("total", 0));
            ret.put("theme", d.getStringExtra("theme"));
            ret.put("dim", d.getFloatExtra("dim", 0f));
            ret.put("keepAwake", d.getBooleanExtra("keepAwake", false));
            if (d.getStringExtra("next") != null) {          // the user picked another book from the shelf
                ret.put("next", d.getStringExtra("next"));
                ret.put("nextMode", d.getStringExtra("nextMode"));
            }
            if (d.getStringExtra("backup") != null) ret.put("backup", d.getStringExtra("backup"));
            JSArray arr = new JSArray();
            int[] marks = d.getIntArrayExtra("marks");
            if (marks != null) for (int m : marks) arr.put(m);
            ret.put("marks", arr);
            String hs = d.getStringExtra("highlights");
            String hfPath = d.getStringExtra("highlightsFile");
            if (hfPath != null) {
                try {
                    File hf = new File(hfPath);
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    try (FileInputStream fi = new FileInputStream(hf)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = fi.read(buf)) > 0) bo.write(buf, 0, n);
                    }
                    hs = new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                    hf.delete();
                } catch (Throwable ignored) { }
            }
            if (hs != null) { try { ret.put("highlights", new JSArray(hs)); } catch (Exception ignored) { } }
        }
        call.resolve(ret);
    }

    // ------------------------------------------------------------------
    // Native pull-to-refresh bridge (see MainActivity.installNativePullRefresh)
    // ------------------------------------------------------------------
    @PluginMethod
    public void setPullRefresh(PluginCall call) {
        Integer bg = null, fg = null;
        try { String b = call.getString("bg"); if (b != null) bg = android.graphics.Color.parseColor(b); } catch (Throwable ignored) { }
        try { String f = call.getString("fg"); if (f != null) fg = android.graphics.Color.parseColor(f); } catch (Throwable ignored) { }
        MainActivity.configurePtr(Boolean.TRUE.equals(call.getBoolean("enabled", false)), bg, fg);
        JSObject r = new JSObject();
        r.put("native", MainActivity.ptr != null);
        call.resolve(r);
    }

    @PluginMethod
    public void refreshDone(PluginCall call) {
        MainActivity.finishPtr();
        call.resolve();
    }

    // ------------------------------------------------------------------
    // Device capability
    // ------------------------------------------------------------------
    @PluginMethod
    public void getDeviceInfo(PluginCall call) {
        JSObject r = new JSObject();
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                r.put("totalMemMb", mi.totalMem / (1024L * 1024L));
                r.put("lowRam", am.isLowRamDevice());
                r.put("memoryClassMb", am.getMemoryClass());
            }
        } catch (Throwable ignored) { }
        try { r.put("cores", Runtime.getRuntime().availableProcessors()); } catch (Throwable ignored) { }
        try { r.put("sdk", Build.VERSION.SDK_INT); } catch (Throwable ignored) { }
        try {
            if (getActivity() != null) {
                r.put("refreshHz", (double) getActivity().getWindowManager().getDefaultDisplay().getRefreshRate());
            }
        } catch (Throwable ignored) { }
        call.resolve(r);
    }

    // ------------------------------------------------------------------
    // Safe-area insets measured natively
    // ------------------------------------------------------------------
    @PluginMethod
    public void getSafeInsets(final PluginCall call) {
        if (getActivity() == null || getBridge() == null || getBridge().getWebView() == null) {
            JSObject none = new JSObject();
            none.put("top", 0);
            none.put("bottom", 0);
            none.put("known", false);
            call.resolve(none);
            return;
        }
        getActivity().runOnUiThread(() -> {
            try {
                final android.webkit.WebView wv = getBridge().getWebView();
                final android.view.View decor = getActivity().getWindow().getDecorView();
                WindowInsetsCompat root = androidx.core.view.ViewCompat.getRootWindowInsets(wv);
                if (root == null) {
                    JSObject none = new JSObject();
                    none.put("top", 0);
                    none.put("bottom", 0);
                    none.put("known", false);
                    call.resolve(none);
                    return;
                }
                androidx.core.graphics.Insets status = root.getInsets(WindowInsetsCompat.Type.statusBars());
                androidx.core.graphics.Insets nav = root.getInsets(WindowInsetsCompat.Type.navigationBars());
                androidx.core.graphics.Insets cut = root.getInsets(WindowInsetsCompat.Type.displayCutout());
                int[] w = new int[2];
                int[] d = new int[2];
                wv.getLocationOnScreen(w);
                decor.getLocationOnScreen(d);
                int topEdge = w[1] - d[1];
                int bottomEdge = (d[1] + decor.getHeight()) - (w[1] + wv.getHeight());
                int overTop = Math.max(0, Math.max(status.top, cut.top) - topEdge);
                int overBottom = Math.max(0, Math.max(nav.bottom, cut.bottom) - bottomEdge);
                float density = getActivity().getResources().getDisplayMetrics().density;
                JSObject out = new JSObject();
                out.put("top", Math.round(overTop / density));
                out.put("bottom", Math.round(overBottom / density));
                out.put("known", true);
                call.resolve(out);
            } catch (Exception e) {
                call.reject(msg(e, "Could not read safe-area insets"));
            }
        });
    }

    // ------------------------------------------------------------------
    // Native Library screen bridge (MuLibraryView inside MainActivity)
    // ------------------------------------------------------------------
    @PluginMethod
    public void showNativeLibrary(final PluginCall call) {
        if (!(getActivity() instanceof MainActivity)) {
            call.unavailable("Native library requires MainActivity");
            return;
        }
        final MainActivity act = (MainActivity) getActivity();
        final org.json.JSONObject data = call.getData();
        act.showNativeLibrary(data);
        JSObject out = new JSObject();
        out.put("shown", true);
        call.resolve(out);
    }

    @PluginMethod
    public void updateNativeLibrary(final PluginCall call) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).updateNativeLibrary(call.getData());
        }
        call.resolve();
    }

    @PluginMethod
    public void hideNativeLibrary(final PluginCall call) {
        if (getActivity() instanceof MainActivity) {
            boolean animated = call.getData().optBoolean("animated", true);
            ((MainActivity) getActivity()).hideNativeLibrary(animated);
        }
        call.resolve();
    }

    @PluginMethod
    public void pauseNativeLibrary(final PluginCall call) {
        if (getActivity() instanceof MainActivity) {
            boolean paused = call.getData().optBoolean("paused", false);
            ((MainActivity) getActivity()).pauseNativeLibrary(paused);
        }
        call.resolve();
    }

    @PluginMethod
    public void showNativeLibraryToast(final PluginCall call) {
        if (getActivity() instanceof MainActivity) {
            String text = call.getString("message");
            if (text == null || text.isEmpty()) text = call.getString("text", "");
            ((MainActivity) getActivity()).showNativeLibraryToast(text);
        }
        call.resolve();
    }
}


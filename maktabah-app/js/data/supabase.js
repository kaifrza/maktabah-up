// Supabase is used ONLY for the book catalogue. The rest of the app (shell, navigation,
// classes/categories fallback, settings, favourites, reader) must keep working when the
// server is slow, blocked or unreachable.

export const SUPABASE_URL = 'https://nyjtwqhcwxnxzerimsch.supabase.co';
export const SUPABASE_PUBLISHABLE_KEY = 'sb_publishable_J_J6MS17c6DYSOrJDgOfRg_KbX5bNV6';

const REQUEST_TIMEOUT_MS = 10000; // hard limit for any single Supabase request
const FAST_FAIL_COOLDOWN_MS = 6000; // after an immediate network error
const TIMEOUT_COOLDOWN_MS = 20000; // after a request that timed out

function withTimeout(promise, ms, label) {
  let timer;
  const timeout = new Promise((_, reject) => { timer = setTimeout(() => reject(new Error(`${label} timed out`)), ms); });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

async function loadCreateClient() {
  try {
    const mod = await withTimeout(import('/vendor/supabase.js'), 4000, 'bundled supabase');
    if (mod && typeof mod.createClient === 'function') return mod.createClient;
  } catch { /* not in APK bundle or missing: fall through to CDN */ }
  
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    console.warn('Offline: skipping the Supabase CDN, running with local data only.');
    return null;
  }
  try {
    const mod = await withTimeout(import('https://cdn.jsdelivr.net/npm/@supabase/supabase-js@2/+esm'), 6000, 'supabase CDN');
    if (mod && typeof mod.createClient === 'function') return mod.createClient;
  } catch (error) {
    console.warn('Supabase library unavailable; running with local data only.', error);
  }
  return null;
}

let downUntil = 0;
/** Forget earlier failures (used before a user-requested retry, and when the network comes back). */
export function resetServerHealth() { downUntil = 0; }
if (typeof window !== 'undefined') window.addEventListener('online', resetServerHealth);

function networkError(message, code) {
  const error = new Error(message);
  error.code = code;
  error.retryable = true;
  return error;
}

async function guardedFetch(input, init = {}) {
  if (Date.now() < downUntil) throw networkError('Server unreachable (waiting before retry)', 'COOLDOWN');
  const controller = new AbortController();
  const outer = init.signal;
  if (outer) {
    if (outer.aborted) controller.abort();
    else outer.addEventListener('abort', () => controller.abort(), { once: true });
  }
  let timedOut = false;
  const timer = setTimeout(() => { timedOut = true;
    controller.abort(); }, REQUEST_TIMEOUT_MS);
  try {
    const response = await fetch(input, { ...init, signal: controller.signal });
    downUntil = 0;
    return response;
  } catch (error) {
    if (timedOut) {
      downUntil = Date.now() + TIMEOUT_COOLDOWN_MS;
      throw networkError('Request timed out', 'TIMEOUT');
    }
    if (!(outer && outer.aborted)) downUntil = Date.now() + FAST_FAIL_COOLDOWN_MS;
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

const OFFLINE_FAILURE = { data: null, count: null, error: { message: 'Supabase library unavailable', code: 'UNAVAILABLE' } };

let resolvedClient = null;
let clientPromise = null;

async function getClient() {
  if (resolvedClient) return resolvedClient;
  if (!clientPromise) {
    clientPromise = loadCreateClient().then(createClient => {
      if (createClient) {
        resolvedClient = createClient(SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, {
          auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
          global: { fetch: guardedFetch }
        });
      }
      return resolvedClient;
    }).finally(() => {
      if (!resolvedClient) clientPromise = null; // allow retry on next online attempt
    });
  }
  return clientPromise;
}

function createQueryChain(table) {
  const steps = [];
  const runQuery = async () => {
    const client = await getClient();
    if (!client) return OFFLINE_FAILURE;
    let q = client.from(table);
    for (const [method, args] of steps) {
      q = q[method](...args);
    }
    return await q;
  };
  const proxy = new Proxy({}, {
    get(_, prop) {
      if (prop === 'then') {
        const p = runQuery();
        return p.then.bind(p);
      }
      if (prop === 'catch') {
        const p = runQuery();
        return p.catch.bind(p);
      }
      if (prop === 'finally') {
        const p = runQuery();
        return p.finally.bind(p);
      }
      return (...args) => {
        steps.push([prop, args]);
        return proxy;
      };
    }
  });
  return proxy;
}

export const supabase = {
  from(table) {
    return createQueryChain(table);
  },
  storage: {
    from(bucket) {
      return {
        getPublicUrl(path) {
          return { data: { publicUrl: `${SUPABASE_URL}/storage/v1/object/public/${bucket}/${encodeURIComponent(path)}` } };
        }
      };
    }
  }
};
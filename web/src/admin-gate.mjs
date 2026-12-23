/**
 * Pure routing decisions for the web build (management console for staff + learner portal for students).
 *
 * Kept framework-free so the same module is used by App.vue and by the node --test suite.
 * No backend calls, no browser globals.
 */

const STAFF_ROLES = new Set(['content_editor', 'reviewer', 'admin']);
const KNOWN_PATHS = new Set(['/', '/login', '/admin', '/learn', '/intro']);

/** Normalize a role from the backend so spacing/case cannot widen access. */
function normalizeRole(role) {
  return typeof role === 'string' ? role.trim().toLowerCase() : '';
}

/** Normalize an SPA path: ignore query/hash, case and trailing slashes. */
function normalizePath(path) {
  if (typeof path !== 'string') return '/';
  let value = path.trim();
  const cut = value.search(/[?#]/);
  if (cut >= 0) value = value.slice(0, cut);
  value = value.toLowerCase();
  if (!value.startsWith('/')) value = '/' + value;
  if (value.length > 1) value = value.replace(/\/+$/, '');
  return value || '/';
}

/** Only the three editorial roles may enter the admin console. */
export function isStaff(role) {
  return STAFF_ROLES.has(normalizeRole(role));
}

/** Students (and only students) land in the learner portal. */
export function isLearner(role) {
  return normalizeRole(role) === 'student';
}

/**
 * Decide where a request lands.
 *
 * @returns {'login'|'admin'|'learn'|'denied'|'not-found'}
 *   login: no recognizable session on a known entry path;
 *   admin: staff on a known entry path (caller should replaceState to /admin);
 *   learn: student on a known entry path (caller should replaceState to /learn);
 *   denied: logged in with an unrecognizable role;
 *   not-found: any unknown path, regardless of session.
 */
export function landingFor(role, path) {
  const target = normalizePath(path);
  if (!KNOWN_PATHS.has(target)) return 'not-found';
  if (isStaff(role)) return 'admin';
  if (isLearner(role)) return 'learn';
  return normalizeRole(role) ? 'denied' : 'login';
}
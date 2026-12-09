const ROLES_PERSONAL = ["LIBRARIAN", "ADMIN"];

function isStaff(user) {
  return Array.isArray(user?.roles) && user.roles.some((role) => ROLES_PERSONAL.includes(role));
}

/** true si el usuario es bibliotecario o administrador (los roles que acepta el backend). */
export function canManageCatalog(user) {
  return isStaff(user);
}

/** US13: la supervisión de préstamos está reservada al personal. */
export function canSuperviseLoans(user) {
  return isStaff(user);
}

/** US16: las estadísticas de la biblioteca están reservadas al personal. */
export function canViewStatistics(user) {
  return isStaff(user);
}

/** US17: la administración de cuentas está reservada a administradores. */
export function canManageUsers(user) {
  return Array.isArray(user?.roles) && user.roles.includes("ADMIN");
}

/** US18: la configuración de las reglas de préstamo está reservada a administradores. */
export function canConfigureLoans(user) {
  return Array.isArray(user?.roles) && user.roles.includes("ADMIN");
}

/** true si el usuario es estudiante: solo ellos pueden pedir préstamos (US07). */
export function isStudent(user) {
  return Array.isArray(user?.roles) && user.roles.includes("STUDENT");
}

import { Link, Navigate } from "react-router";
import { useAuth } from "../sesion/AuthContext.js";
import { canConfigureLoans, canManageCatalog, canManageUsers, canSuperviseLoans, canViewStatistics, isStudent } from "../sesion/roles.js";
import { PanelMensaje } from "../../../shared/ui/pagina.jsx";

/** Qué exige cada tipo de ruta y qué se explica si el usuario no lo cumple. */
const PERMISOS = {
  administrador: {
    permitido: canManageUsers,
    mensaje: "Solo administradores pueden gestionar las cuentas de usuarios.",
  },
  configuracion: {
    permitido: canConfigureLoans,
    mensaje: "Solo administradores pueden configurar las reglas de préstamo.",
  },
  personal: {
    permitido: canManageCatalog,
    mensaje: "Solo bibliotecarios y administradores pueden gestionar el catálogo.",
  },
  supervision: {
    permitido: canSuperviseLoans,
    mensaje: "Solo bibliotecarios y administradores pueden supervisar los préstamos.",
  },
  estadisticas: {
    permitido: canViewStatistics,
    mensaje: "Solo bibliotecarios y administradores pueden consultar las estadísticas.",
  },
  estudiante: {
    permitido: isStudent,
    mensaje: "Esta sección solo está disponible para estudiantes.",
  },
};

/**
 * Ruta que exige sesión iniciada y, opcionalmente, un rol: "personal" (bibliotecario o
 * administrador, #52), "supervision" (US13), "estadisticas" (US16), "administrador" (US17),
 * "configuracion" (US18) o "estudiante". Sin sesión lleva al login.
 */
export default function RutaProtegida({ rol, children }) {
  const { user, status } = useAuth();

  if (status === "checking") {
    return <p role="status" className="py-10 text-center text-muted-foreground">Comprobando sesión…</p>;
  }
  if (status === "error") return null;
  if (!user) return <Navigate to="/login" replace />;

  const permiso = rol && PERMISOS[rol];
  if (permiso && !permiso.permitido(user)) {
    return (
      <PanelMensaje role="alert" titulo="No tienes permiso">
        <p>{permiso.mensaje}</p>
        <Link to="/catalogo">Volver al catálogo</Link>
      </PanelMensaje>
    );
  }
  return children;
}

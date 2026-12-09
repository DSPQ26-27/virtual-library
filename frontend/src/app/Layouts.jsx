import { useState } from "react";
import { Link, NavLink, Outlet } from "react-router";
import { LogOut } from "lucide-react";
import { useAuth } from "../features/usuarios/sesion/AuthContext.js";
import { canConfigureLoans, canManageCatalog, canManageUsers, canSuperviseLoans, canViewStatistics, isStudent } from "../features/usuarios/sesion/roles.js";
import { cn } from "../shared/lib/utils.js";
import { Button } from "../shared/ui/button.jsx";
import { Aviso } from "../shared/ui/aviso.jsx";
import PortadaGenerada from "../features/catalogo/components/PortadaGenerada.jsx";
import AvisosProvider from "../features/prestamos/components/AvisosProvider.jsx";
import IndicadorAvisos from "../features/prestamos/components/IndicadorAvisos.jsx";

function Marca({ className }) {
  return (
    <span className={cn("text-xl font-extrabold tracking-[-0.02em] whitespace-nowrap", className)}>
      Biblioteca <span className="text-primary">Virtual</span>
    </span>
  );
}

/** Aviso de error al comprobar la sesión (se muestra en todas las pantallas). */
function AvisoSesion({ className }) {
  const { status, sessionError, busy, retrySession } = useAuth();
  if (status !== "error") return null;
  return (
    <section className={cn("mx-auto w-full max-w-[1240px] px-4 pt-4 sm:px-8", className)} aria-label="Estado de conexión">
      <Aviso tipo="error" className="flex-wrap items-center">
        <p role="alert">{sessionError}</p>
        <Button size="sm" variant="outline" className="mt-2" disabled={busy} onClick={retrySession}>
          Reintentar comprobación
        </Button>
      </Aviso>
    </section>
  );
}

function iniciales(nombre = "") {
  const partes = nombre.trim().split(/\s+/).filter(Boolean);
  return ((partes[0]?.[0] ?? "") + (partes[1]?.[0] ?? "")).toUpperCase() || "?";
}

const enlaceNav = ({ isActive }) => cn(
  "inline-flex h-9 shrink-0 items-center rounded-full px-3.5 text-sm no-underline transition-colors",
  isActive ? "bg-muted font-bold text-foreground" : "text-muted-foreground hover:bg-muted/60 hover:text-foreground"
);

/** Pantallas de la aplicación: cabecera con navegación y el contenido debajo. */
export function AppLayout() {
  const { user, status } = useAuth();
  const contenido = <ContenidoAppLayout />;
  return status === "ready" && isStudent(user)
    ? <AvisosProvider key={user.id}>{contenido}</AvisosProvider> : contenido;
}

function ContenidoAppLayout() {
  const { user, status, busy, logout } = useAuth();
  const [logoutError, setLogoutError] = useState("");
  const authenticated = status === "ready" && user !== null;

  async function handleLogout() {
    setLogoutError("");
    try {
      await logout();
    } catch (error) {
      setLogoutError(error.message);
    }
  }

  return (
    <div className="min-h-screen">
      <header className="sticky top-0 z-20 border-b border-border bg-background/95 backdrop-blur supports-[backdrop-filter]:bg-background/80">
        <div className="mx-auto flex max-w-[1240px] flex-wrap items-center gap-x-6 gap-y-2 px-4 py-3 sm:px-8">
          <Link to={authenticated ? "/catalogo" : "/login"} className="no-underline" aria-label="Biblioteca Virtual, inicio">
            <Marca />
          </Link>

          <nav aria-label="Navegación principal" className="order-last -mx-1 flex w-full min-w-0 gap-1 overflow-x-auto px-1 pb-1 md:order-none md:w-auto md:flex-1 md:pb-0">
            {authenticated ? (
              <>
                <NavLink to="/catalogo" className={enlaceNav}>Catálogo</NavLink>
                {isStudent(user) && <NavLink to="/mi-biblioteca" className={enlaceNav}>Mi biblioteca</NavLink>}
                {isStudent(user) && <NavLink to="/mis-prestamos" className={enlaceNav}>Mis préstamos</NavLink>}
                {isStudent(user) && <NavLink to="/mis-reservas" className={enlaceNav}>Mis reservas</NavLink>}
                {canManageCatalog(user) && <NavLink to="/admin/libros/nuevo" className={enlaceNav}>Añadir libro</NavLink>}
                {canSuperviseLoans(user) && <NavLink to="/admin/prestamos" className={enlaceNav}>Supervisión de préstamos</NavLink>}
                {canViewStatistics(user) && <NavLink to="/admin/estadisticas" className={enlaceNav}>Estadísticas</NavLink>}
                {canManageUsers(user) && <NavLink to="/admin/usuarios" className={enlaceNav}>Administración de usuarios</NavLink>}
                {canConfigureLoans(user) && <NavLink to="/admin/configuracion-prestamos" className={enlaceNav}>Reglas de préstamo</NavLink>}
              </>
            ) : status !== "checking" && (
              <>
                <NavLink to="/login" className={enlaceNav}>Iniciar sesión</NavLink>
                <NavLink to="/registro" className={enlaceNav}>Crear cuenta</NavLink>
              </>
            )}
          </nav>

          {authenticated && (
            <div className="ml-auto flex items-center gap-3">
              {isStudent(user) && <IndicadorAvisos />}
              <span aria-hidden="true" className="grid size-9 place-items-center rounded-full bg-primary text-[13px] font-extrabold text-primary-foreground">
                {iniciales(user.nombre)}
              </span>
              <span className="hidden max-w-40 truncate text-sm text-muted-foreground sm:inline">{user.nombre}</span>
              <Button variant="ghost" size="sm" disabled={busy} onClick={handleLogout}>
                <LogOut aria-hidden="true" />
                <span className="sr-only sm:not-sr-only">{busy ? "Cerrando sesión…" : "Cerrar sesión"}</span>
              </Button>
            </div>
          )}
        </div>
      </header>

      <AvisoSesion />
      {logoutError && (
        <div className="mx-auto max-w-[1240px] px-4 pt-4 sm:px-8">
          <Aviso tipo="error"><p role="alert">{logoutError}</p></Aviso>
        </div>
      )}

      <main className="mx-auto w-full max-w-[1240px] px-4 pt-6 pb-16 sm:px-8">
        <Outlet />
      </main>
    </div>
  );
}

// Muro decorativo de las pantallas de acceso: portadas generadas de clásicos de cada categoría.
const MURO = [
  ["Cien años de soledad", "Gabriel García Márquez", "Literatura"], ["Cosmos", "Carl Sagan", "Ciencias"],
  ["SPQR", "Mary Beard", "Historia"], ["Ética", "Baruch Spinoza", "Filosofía"],
  ["Clean Code", "Robert C. Martin", "Informática"], ["La riqueza de las naciones", "Adam Smith", "Economía"],
  ["Rayuela", "Julio Cortázar", "Literatura"], ["El espíritu de las leyes", "Montesquieu", "Derecho"],
  ["Historia del arte", "E. H. Gombrich", "Arte"], ["El hombre en busca de sentido", "Viktor Frankl", "Psicología"],
  ["El príncipe", "Nicolás Maquiavelo", "Política"], ["Pedagogía del oprimido", "Paulo Freire", "Educación"],
  ["Meditaciones", "Marco Aurelio", "Filosofía"], ["El origen de las especies", "Charles Darwin", "Ciencias"],
  ["Momo", "Michael Ende", "Infantil y juvenil"], ["Refactoring", "Martin Fowler", "Informática"],
  ["El hereje", "Miguel Delibes", "Historia"], ["Anatomía de Gray", "Henry Gray", "Medicina"],
  ["Poeta en Nueva York", "Federico García Lorca", "Literatura"], ["Estructuras", "J. E. Gordon", "Ingeniería"],
];

/** Pantallas de acceso (login y registro): muro de portadas a un lado y el formulario al otro. */
export function AuthLayout({ children, pie }) {
  return (
    <div className="flex min-h-screen flex-col lg:flex-row">
      <section aria-hidden="true" className="relative h-48 shrink-0 overflow-hidden sm:h-64 lg:h-auto lg:flex-[1_1_600px]">
        <div className="absolute -inset-x-16 -top-24 grid grid-cols-5 gap-3 [transform:rotate(-8deg)] sm:gap-4 lg:-inset-y-10 lg:-right-5 lg:-left-16">
          {MURO.map(([titulo, autor, categoria], index) => (
            <PortadaGenerada key={titulo} titulo={titulo} autor={autor} categoria={categoria}
              className={cn("shadow-[0_14px_30px_rgba(0,0,0,.45)]", index % 3 === 1 ? "opacity-60" : "opacity-90")} />
          ))}
        </div>
        <div className="absolute inset-0 bg-gradient-to-b from-transparent from-40% to-background lg:bg-gradient-to-r lg:from-55%" />
      </section>

      <section className="relative flex flex-1 items-center justify-center px-4 py-10 sm:px-8 lg:flex-[1_1_420px]">
        <div className="w-full max-w-[380px]">
          <Link to="/login" className="mb-6 inline-block no-underline"><Marca /></Link>
          <AvisoSesion className="mb-4 px-0 pt-0 sm:px-0" />
          {children}
          {pie && <p className="mt-6 text-muted-foreground">{pie}</p>}
        </div>
      </section>
    </div>
  );
}

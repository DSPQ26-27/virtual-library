import { useEffect, useRef, useState } from "react";
import { Link } from "react-router";
import { useAuth } from "../../usuarios/sesion/AuthContext.js";
import { retireBook } from "../servicios/catalogAdmin.js";
import { useBusquedaCatalogo, useCategorias } from "../hooks/useCatalogo.js";
import { canManageCatalog, isStudent } from "../../usuarios/sesion/roles.js";
import { formatDueDate } from "../../prestamos/servicios/loans.js";
import LoanButton from "../../prestamos/components/LoanButton.jsx";
import PortadaGenerada from "./PortadaGenerada.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { buttonVariants } from "../../../shared/ui/button-variants.js";
import { Ayuda, Label, Select } from "../../../shared/ui/form.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";
import { estiloPortada } from "../lib/portadas.js";
import { cn } from "../../../shared/lib/utils.js";
import { Plus, RotateCw, Search } from "lucide-react";
import WaitlistButton from "../../prestamos/components/WaitlistButton.jsx";

export default function CatalogPage() {
  const { user } = useAuth();
  // Gestión del catálogo (#52): solo bibliotecarios y administradores
  const staff = canManageCatalog(user);
  // Préstamos (#59): solo estudiantes
  const student = isStudent(user);
  const [prestamo, setPrestamo] = useState({ phase: "idle", message: "" });
  const [confirmando, setConfirmando] = useState(null);
  const [retirada, setRetirada] = useState({ phase: "idle", message: "" });
  const [draft, setDraft] = useState("");
  const { query, state, loading, ready, failed, reload, filter, ...busqueda } = useBusquedaCatalogo();
  const categories = useCategorias();
  const summaryRef = useRef(null);
  const focusAfterPaging = useRef(false);

  useEffect(() => {
    if (!loading && focusAfterPaging.current) {
      summaryRef.current?.focus();
      focusAfterPaging.current = false;
    }
  }, [loading]);

  function search(event) {
    event.preventDefault();
    busqueda.search(draft);
  }

  function clearFilters() {
    setDraft("");
    busqueda.clearFilters();
  }

  async function retirar(book) {
    setRetirada({ phase: "saving", message: "" });
    try {
      await retireBook(book.id); // DELETE /api/libros/{id} (retirada lógica)
      setConfirmando(null);
      setRetirada({ phase: "done", message: `«${book.titulo}» se ha retirado del catálogo.` });
      reload(); // el backend ya no devuelve el libro retirado
    } catch (error) {
      if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
      setRetirada({ phase: "error", message: error.message || "No se ha podido retirar el libro." });
    }
  }

  function prestamoHecho(loan) {
    setPrestamo({
      phase: "done",
      message: `Préstamo confirmado: «${loan.titulo}» (ejemplar ${loan.ejemplarCodigo}). ` +
        `Devuélvelo antes del ${formatDueDate(loan.fechaVencimiento)}.`,
    });
    reload(); // el libro puede dejar de estar disponible
  }

  function prestamoFallido(error) {
    if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
    setPrestamo({ phase: "error", message: error.message || "No se ha podido realizar el préstamo." });
    if (error.code === "SIN_EJEMPLARES") reload(); // otra persona se llevó la última copia
  }

  function changePage(page) {
    focusAfterPaging.current = true;
    busqueda.changePage(page);
  }

  const titulo = TITULOS[query.vista] ?? "Catálogo";
  const colorCategoria = query.categoria ? estiloPortada({ categoria: query.categoria }) : null;

  return (
    <section className="catalogo" aria-labelledby="catalogo-titulo">
      <div className="catalogo__filtros grid grid-cols-1 gap-3">
        <form className="catalogo__buscador" onSubmit={search} role="search" aria-label="Buscar en el catálogo">
          <label htmlFor="catalogo-busqueda" className="sr-only">Buscar por título o autor</label>
          <div className="flex h-[52px] min-w-0 items-center gap-2 rounded-full border border-[#343944] bg-card pr-1.5 pl-4 focus-within:border-primary focus-within:ring-2 focus-within:ring-primary/40">
            <Search aria-hidden="true" className="size-5 shrink-0 text-muted-foreground" />
            <input id="catalogo-busqueda" type="search" value={draft} placeholder="Título, autor o ISBN"
              className="h-full w-0 min-w-0 flex-1 border-0 bg-transparent text-base font-medium text-foreground placeholder:text-subtle-foreground focus:outline-none"
              onChange={(event) => setDraft(event.target.value)} aria-describedby="catalogo-ayuda" />
            <Button type="submit" size="sm" className="catalogo__buscar h-10 px-5">Buscar</Button>
          </div>
          <p className="catalogo__ayuda mt-1.5 mb-0 pl-4 text-[13px] text-subtle-foreground" id="catalogo-ayuda">
            También puedes buscar por ISBN. Pulsa Buscar o Enter para aplicar el texto.
          </p>
        </form>

        <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
          <fieldset className="catalogo__vistas m-0 min-w-0 border-0 p-0">
            <legend className="sr-only">Vista del catálogo</legend>
            <div className="catalogo__opciones flex flex-wrap gap-1.5">
              {VISTAS.map(([value, label]) => (
                <label key={value} className={cn(
                  "catalogo__opcion relative inline-flex h-10 cursor-pointer items-center rounded-full px-4 text-sm transition-colors has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-ring",
                  query.vista === value ? "bg-foreground font-bold text-background" : "border border-[#343944] text-foreground hover:bg-muted"
                )}>
                  <input type="radio" name="catalogo-vista" value={value} checked={query.vista === value}
                    className="absolute inset-0 m-0 cursor-pointer appearance-none rounded-full opacity-0"
                    onChange={() => filter("vista", value)} />
                  {label}
                </label>
              ))}
            </div>
          </fieldset>

          <div className="catalogo__campo relative w-full min-w-0 sm:w-64">
            <Label htmlFor="catalogo-categoria" className="sr-only">Categoría</Label>
            {colorCategoria && (
              <span aria-hidden="true" className="pointer-events-none absolute top-1/2 left-3 z-10 size-5 -translate-y-1/2 rounded-full"
                style={{ background: colorCategoria.fondo }} />
            )}
            <Select id="catalogo-categoria" value={query.categoria}
              className={cn("h-10 rounded-full text-sm font-semibold", colorCategoria && "pl-10")}
              aria-describedby="catalogo-categoria-estado"
              disabled={categories.phase !== "ready"}
              onChange={(event) => filter("categoria", event.target.value)}>
              <option value="">Todas las categorías</option>
              {categories.items.map((category) => <option key={category} value={category}>{category}</option>)}
            </Select>
          </div>

          <Button variant="ghost" size="sm" className="h-10" onClick={clearFilters}>Limpiar filtros</Button>
        </div>

        {query.categoria && <Ayuda className="catalogo__ayuda mt-0">Categoría seleccionada: {query.categoria}</Ayuda>}
        <div id="catalogo-categoria-estado" className="catalogo__categorias-estado text-[13px] text-muted-foreground empty:hidden" role="status" aria-atomic="true">
          {categories.phase === "loading" && <p className="m-0">Cargando categorías…</p>}
        </div>
        {categories.phase === "error" && (
          <div className="catalogo__categorias-estado flex flex-wrap items-center gap-3">
            <p role="alert" className="catalogo__error m-0 text-sm text-destructive-text">{categories.message} Puedes seguir buscando libros.</p>
            <Button variant="outline" size="sm" onClick={categories.reintentar}>Reintentar categorías</Button>
          </div>
        )}
      </div>

      <CabeceraPagina id="catalogo-titulo" titulo={titulo} className="catalogo__cabecera mt-8 mb-2"
        acciones={<>
          {staff && (
            <Link className={cn(buttonVariants({ size: "sm" }), "catalogo__enlace")} to="/admin/libros/nuevo">
              <Plus aria-hidden="true" />Añadir libro
            </Link>
          )}
          <Button variant="outline" size="sm" className="catalogo__actualizar" onClick={reload} disabled={loading}>
            <RotateCw aria-hidden="true" />{failed ? "Reintentar" : "Actualizar"}
          </Button>
        </>}
      />

      <p ref={summaryRef} tabIndex={-1} className="catalogo__resumen mt-0 mb-5 text-sm text-muted-foreground focus:outline-none focus-visible:text-foreground" role="status" aria-atomic="true">
        {loading ? "Cargando catálogo…" : ready
          ? `Total de libros encontrados: ${state.data.totalElements}${state.data.totalPages > 0 ? ` · Página ${state.data.page + 1} de ${state.data.totalPages}` : ""}`
          : failed ? "No se pudo actualizar el catálogo." : ""}
      </p>

      <div className="grid gap-3 empty:hidden">
        <Mensaje role="alert" tipo="error" visible={failed} texto={state.message} />
        <Mensaje live tipo="exito" visible={retirada.phase === "done"} texto={retirada.message} />
        <Mensaje role="alert" tipo="error" visible={retirada.phase === "error"} texto={retirada.message} />
        <Mensaje live tipo="exito" visible={prestamo.phase === "done"} texto={prestamo.message} />
        <Mensaje role="alert" tipo="error" visible={prestamo.phase === "error"} texto={prestamo.message} />
      </div>

      <div aria-busy={loading} className="mt-5">
        {loading && <EstanteriaCargando />}

        {ready && state.data.content.length === 0 && (
          <p className="catalogo__vacio rounded-2xl border border-dashed border-border px-6 py-12 text-center text-muted-foreground" role="status">
            {query.q || query.categoria || query.vista !== "TODOS"
              ? "No se encontraron resultados con estos filtros."
              : "Todavía no hay libros en el catálogo."}
          </p>
        )}

        {ready && state.data.content.length > 0 && (
          <ul className="catalogo__lista m-0 grid list-none grid-cols-2 gap-x-4 gap-y-7 p-0 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6" aria-label="Libros del catálogo">
            {state.data.content.map((book) => (
              <li key={book.id} className="min-w-0">
                <article className="catalogo__libro flex h-full min-w-0 flex-col">
                  <Link to={`/libros/${book.id}`} tabIndex={-1} aria-hidden="true"
                    className="block transition-transform duration-200 motion-safe:hover:-translate-y-1">
                    {/* Categoría y foto vienen en el listado (GET /api/libros). */}
                    <PortadaGenerada titulo={book.titulo} autor={book.autor} categoria={book.categoria ?? query.categoria} portadaUrl={book.portadaUrl} />
                  </Link>

                  <h3 className="mt-2.5 mb-0 text-sm leading-snug font-bold break-words">
                    <Link to={`/libros/${book.id}`} className="no-underline hover:text-primary-text hover:underline">{book.titulo}</Link>
                  </h3>
                  <p className="m-0 text-[13px] break-words text-subtle-foreground">{book.autor}</p>
                  <p className={cn(
                    "catalogo__estado mt-1 mb-0 inline-flex items-center gap-1.5 text-[13px] font-semibold",
                    book.disponible ? "catalogo__estado--disponible text-foreground" : "catalogo__estado--ocupado text-subtle-foreground"
                  )}>
                    <span aria-hidden="true" className={cn("size-2 shrink-0 rounded-full", book.disponible ? "bg-primary" : "bg-[#4a505c]")} />
                    {book.disponible ? "Disponible" : "Sin ejemplares disponibles"}
                  </p>

                  <div className="mt-auto grid gap-2 pt-3 empty:hidden">
                    {student && (
                      <LoanButton book={book} onLoaned={prestamoHecho} onError={prestamoFallido} />
                    )}
                    {student && <WaitlistButton book={book} />}

                    {staff && (
                      <div className="catalogo__gestion grid gap-2">
                        {confirmando === book.id ? (
                          <div className="grid gap-2 rounded-xl border border-destructive/50 bg-destructive-surface p-3">
                            <p className="catalogo__confirmacion m-0 text-[13px] text-destructive-text" role="alert">
                              ¿Retirar «{book.titulo}» del catálogo? No se borrará ni se perderán sus ejemplares.
                            </p>
                            <div className="flex flex-wrap gap-2">
                              <Button size="sm" variant="destructive" className="catalogo__retirar"
                                disabled={retirada.phase === "saving"} onClick={() => retirar(book)}>
                                {retirada.phase === "saving" ? "Retirando…" : "Sí, retirar"}
                              </Button>
                              <Button size="sm" variant="ghost" disabled={retirada.phase === "saving"}
                                onClick={() => setConfirmando(null)}>
                                Cancelar
                              </Button>
                            </div>
                          </div>
                        ) : (
                          <div className="flex flex-wrap gap-1.5">
                            <Link className={cn(buttonVariants({ variant: "secondary", size: "sm" }), "catalogo__enlace")}
                              to={`/libros/${book.id}/ejemplares`}>
                              Ejemplares
                            </Link>
                            <Link className={cn(buttonVariants({ variant: "outline", size: "sm" }), "catalogo__enlace")}
                              to={`/admin/libros/${book.id}/editar`} aria-label={`Editar «${book.titulo}»`}>
                              Editar
                            </Link>
                            <Button size="sm" variant="destructive" className="catalogo__retirar"
                              aria-label={`Retirar «${book.titulo}»`}
                              onClick={() => {
                                setConfirmando(book.id);
                                setRetirada({ phase: "idle", message: "" });
                              }}>
                              Retirar
                            </Button>
                          </div>
                        )}
                      </div>
                    )}
                  </div>
                </article>
              </li>
            ))}
          </ul>
        )}
      </div>

      {(ready || loading) && state.data?.totalPages > 0 && (
        <nav className="catalogo__paginacion mt-10 flex flex-wrap items-center justify-center gap-3" aria-label="Paginación del catálogo">
          <Button variant="outline" disabled={loading || state.data.page === 0}
            onClick={() => changePage(state.data.page - 1)}>Anterior</Button>
          <span className="catalogo__pagina grid min-w-40 text-center text-sm font-semibold">
            {loading ? "Actualizando página…" : <>Página {state.data.page + 1} de {state.data.totalPages}<small className="font-normal text-subtle-foreground">{state.data.size} libros por página</small></>}
          </span>
          <Button variant="outline" disabled={loading || state.data.page + 1 >= state.data.totalPages}
            onClick={() => changePage(state.data.page + 1)}>Siguiente</Button>
        </nav>
      )}
    </section>
  );
}

const VISTAS = [["TODOS", "Todos"], ["BIBLIOTECA", "En biblioteca"], ["DISPONIBLES", "Disponibles"]];
const TITULOS = { TODOS: "Todo el catálogo", BIBLIOTECA: "En la biblioteca", DISPONIBLES: "Disponibles ahora" };

/**
 * Contenedor de un mensaje: siempre presente (para que los lectores de pantalla lo anuncien)
 * y con el aviso dentro solo cuando hay algo que decir.
 */
function Mensaje({ role, live, tipo, visible, texto }) {
  return (
    <div role={role} aria-live={live ? "polite" : undefined} aria-atomic="true" className="empty:hidden">
      {visible && <Aviso tipo={tipo}><p className={tipo === "error" ? "catalogo__error" : "catalogo__exito"}>{texto}</p></Aviso>}
    </div>
  );
}

/** Portadas vacías mientras carga la página del catálogo. */
function EstanteriaCargando() {
  return (
    <div aria-hidden="true" className="grid grid-cols-2 gap-x-4 gap-y-7 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6">
      {Array.from({ length: 12 }, (_, index) => (
        <div key={index}>
          <div className="aspect-[2/3] rounded-md bg-card motion-safe:animate-pulse" />
          <div className="mt-3 h-3.5 w-4/5 rounded bg-card" />
          <div className="mt-2 h-3 w-1/2 rounded bg-card" />
        </div>
      ))}
    </div>
  );
}

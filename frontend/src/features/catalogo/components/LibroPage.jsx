import { useEffect, useState } from "react";
import { Link, useParams } from "react-router";
import { ChevronLeft } from "lucide-react";
import { useAuth } from "../../usuarios/sesion/AuthContext.js";
import { canManageCatalog, isStudent } from "../../usuarios/sesion/roles.js";
import { getBook } from "../servicios/catalogAdmin.js";
import { getEjemplares } from "../servicios/ejemplares.js";
import { getBooks } from "../servicios/books.js";
import { formatDueDate } from "../../prestamos/servicios/loans.js";
import { estiloPortada, tieneCategoria } from "../lib/portadas.js";
import { fechaCorta, hoyISO, sumarDias } from "../../../shared/lib/fechas.js";
import { cn } from "../../../shared/lib/utils.js";
import PortadaGenerada from "./PortadaGenerada.jsx";
import LoanButton from "../../prestamos/components/LoanButton.jsx";
import WaitlistButton from "../../prestamos/components/WaitlistButton.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { buttonVariants } from "../../../shared/ui/button-variants.js";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";

/** Ficha del libro (/libros/:id): portada, datos, disponibilidad, préstamo y libros de la misma categoría. */
export default function LibroPage() {
  const { id } = useParams();
  return <LibroContent key={id} libroId={id} />;
}

function LibroContent({ libroId }) {
  const { user } = useAuth();
  const staff = canManageCatalog(user);
  const student = isStudent(user);
  const libro = usePeticion(
    (signal) => Promise.all([getBook(libroId, { signal }), getEjemplares(libroId, { signal })])
      .then(([book, ejemplares]) => ({ book, ejemplares })),
    [libroId],
    { conservarDatos: true },
  );
  const [prestamo, setPrestamo] = useState({ phase: "idle", message: "" });
  const loading = libro.cargando;

  function prestamoHecho(loan) {
    setPrestamo({
      phase: "done",
      message: `Préstamo confirmado: «${loan.titulo}» (ejemplar ${loan.ejemplarCodigo}). ` +
        `Devuélvelo antes del ${formatDueDate(loan.fechaVencimiento)}.`,
    });
    libro.recargar();
  }

  function prestamoFallido(error) {
    if (error.status === 401) return; // el cliente HTTP ya ha cerrado la sesión
    setPrestamo({ phase: "error", message: error.message || "No se ha podido realizar el préstamo." });
    if (error.code === "SIN_EJEMPLARES") libro.recargar();
  }

  if (libro.error && !loading) {
    return (
      <section aria-labelledby="libro-error" className="mx-auto max-w-xl py-10">
        <h1 id="libro-error" className="m-0 font-serif text-4xl font-normal">No se ha podido abrir el libro</h1>
        <div role="alert" className="mt-4"><Aviso tipo="error"><p>{libro.error}</p></Aviso></div>
        <p className="mt-6 flex flex-wrap gap-3">
          <Button variant="outline" onClick={() => libro.recargar()}>Reintentar</Button>
          <Link to="/catalogo" className={buttonVariants({ variant: "ghost" })}>Volver al catálogo</Link>
        </p>
      </section>
    );
  }

  if (!libro.datos) {
    return <p role="status" className="py-10 text-center text-muted-foreground">Cargando libro…</p>;
  }

  const { book, ejemplares } = libro.datos;
  const activos = ejemplares.ejemplares.filter((ejemplar) => ejemplar.activo);
  const disponible = ejemplares.disponibles > 0;
  const { fondo } = estiloPortada({ titulo: book.titulo, categoria: book.categoria });
  const meta = [book.categoria, book.anioPublicacion, book.editorial].filter(Boolean).join(" · ");
  const devolucion = fechaCorta(sumarDias(hoyISO(), 30));

  return (
    <article aria-labelledby="libro-titulo" aria-busy={loading}>
      <section
        className="-mx-4 -mt-6 px-4 pt-4 sm:-mx-8 sm:px-8 xl:mx-0 xl:mt-0 xl:rounded-2xl"
        style={{ background: `linear-gradient(rgba(20,22,27,.5), rgba(20,22,27,.78)), ${fondo}` }}
      >
        <Link to="/catalogo" className="inline-flex h-10 items-center gap-1.5 rounded-full bg-black/30 px-3.5 text-sm font-bold no-underline hover:bg-black/45">
          <ChevronLeft aria-hidden="true" className="size-4" />Volver al catálogo
        </Link>
        <div className="mx-auto flex max-w-[1180px] flex-col items-center gap-6 pt-6 pb-8 sm:flex-row sm:items-end sm:gap-11 sm:pb-0">
          <PortadaGenerada
            titulo={book.titulo} autor={book.autor} categoria={book.categoria} portadaUrl={book.portadaUrl}
            className="w-[180px] shrink-0 rounded-lg shadow-[0_30px_60px_rgba(0,0,0,.5)] sm:-mb-16 sm:w-[250px]"
          />
          <div className="min-w-0 text-center sm:pb-8 sm:text-left">
            {meta && <p className="m-0 text-sm font-bold text-foreground/85">{meta}</p>}
            <h1 id="libro-titulo" className="mt-1 mb-0 font-serif text-[clamp(2.4rem,6vw,4.25rem)] leading-none font-normal break-words">
              {book.titulo}
            </h1>
            <p className="mt-2 mb-0 text-lg font-semibold">{book.autor}</p>
          </div>
        </div>
      </section>

      <div className="mx-auto flex max-w-[1180px] flex-col gap-x-11 pt-7 sm:flex-row">
        <div aria-hidden="true" className="hidden shrink-0 sm:block sm:w-[250px]" />
        <div className="min-w-0 flex-1">
          {staff && book.retirado && (
            <Aviso tipo="error" className="mb-4"><p>Este libro está retirado del catálogo.</p></Aviso>
          )}

          <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
            {student && disponible && (
              <LoanButton grande book={{ ...book, disponible }} onLoaned={prestamoHecho} onError={prestamoFallido} />
            )}
            {student && !disponible && activos.length > 0 && <WaitlistButton grande book={{ ...book, disponible }} />}
            {staff && (
              <>
                <Link to={`/admin/libros/${book.id}/editar`} className={buttonVariants()}>Editar libro</Link>
                <Link to={`/libros/${book.id}/ejemplares`} className={buttonVariants({ variant: "outline" })}>Gestionar ejemplares</Link>
              </>
            )}
            <p className="m-0 text-[#e7e2d9]">
              {activos.length === 0
                ? "La biblioteca todavía no tiene ejemplares de este libro."
                : <>
                  <strong>{ejemplares.disponibles} de {activos.length}</strong> {activos.length === 1 ? "ejemplar libre" : "ejemplares libres"}
                  {student && disponible && <> · si lo pides hoy, lo devuelves el <strong>{devolucion}</strong></>}
                  {!disponible && " · todos prestados ahora mismo"}
                </>}
            </p>
          </div>

          <div className="mt-4 grid gap-3 empty:hidden">
            <div aria-live="polite" aria-atomic="true" className="empty:hidden">
              {prestamo.phase === "done" && <Aviso tipo="exito"><p>{prestamo.message}</p></Aviso>}
            </div>
            <div role="alert" aria-atomic="true" className="empty:hidden">
              {prestamo.phase === "error" && <Aviso tipo="error"><p>{prestamo.message}</p></Aviso>}
            </div>
          </div>

          {book.descripcion && (
            <p className="mt-6 mb-0 max-w-[62ch] text-base whitespace-pre-line text-[#d8d3ca]">{book.descripcion}</p>
          )}

          <div className="mt-7 flex flex-wrap gap-x-10 gap-y-6">
            <dl className="m-0 grid grid-cols-[auto_1fr] gap-x-6 gap-y-1.5 sm:grid-flow-col sm:grid-cols-none sm:grid-rows-[auto_auto]">
              {[["ISBN", book.isbn], ["Editorial", book.editorial], ["Año", book.anioPublicacion], ["Categoría", book.categoria]]
                .filter(([, valor]) => valor)
                .map(([etiqueta, valor]) => (
                  <div key={etiqueta} className="contents sm:block">
                    <dt className="text-[13px] text-subtle-foreground">{etiqueta}</dt>
                    <dd className="m-0 font-semibold break-all">{valor}</dd>
                  </div>
                ))}
            </dl>

            {activos.length > 0 && (
              <ul aria-label="Ejemplares" className="m-0 flex list-none flex-wrap gap-2 p-0">
                {activos.map((ejemplar) => (
                  <li key={ejemplar.id} className="rounded-[10px] bg-card px-3 py-2 text-[13px]">
                    <strong className="block">{ejemplar.codigo}</strong>
                    {ejemplar.estado === "DISPONIBLE"
                      ? <span className="font-bold text-primary-text">Libre</span>
                      : <span className="text-subtle-foreground">Prestado</span>}
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      </div>

      {tieneCategoria(book.categoria) && <MismaBalda book={book} />}
    </article>
  );
}

/**
 * «En la misma balda»: otros libros de la misma categoría, con la API actual del catálogo
 * (GET /api/libros?categoria=…). Empieza en una página que depende del libro para no
 * mostrar siempre los primeros por orden alfabético. Si falla, la sección no aparece.
 */
function MismaBalda({ book }) {
  const [libros, setLibros] = useState([]);

  useEffect(() => {
    const controller = new AbortController();
    const consulta = { categoria: book.categoria, vista: "TODOS", size: 8, sort: "titulo,asc", signal: controller.signal };
    getBooks({ ...consulta, page: 0 })
      .then((primera) => primera.totalPages > 1
        ? getBooks({ ...consulta, page: book.id % primera.totalPages })
        : primera)
      .then((pagina) => setLibros(pagina.content.filter((libro) => libro.id !== book.id).slice(0, 7)))
      .catch(() => { /* sección opcional: si falla, no se muestra */ });
    return () => controller.abort();
  }, [book.id, book.categoria]);

  if (libros.length === 0) return null;

  return (
    <section aria-labelledby="balda-titulo" className="mx-auto mt-14 max-w-[1180px]">
      <h2 id="balda-titulo" className="m-0 text-lg font-extrabold">En la misma balda</h2>
      <p className="mt-0.5 mb-4 text-sm text-muted-foreground">Más libros de {book.categoria}.</p>
      <ul className="m-0 grid list-none grid-cols-3 gap-4 p-0 sm:grid-cols-4 lg:grid-cols-7">
        {libros.map((libro, index) => (
          <li key={libro.id} className={cn("min-w-0", index >= 4 ? "hidden lg:block" : index >= 3 && "hidden sm:block")}>
            <Link to={`/libros/${libro.id}`} className="group block no-underline">
              <PortadaGenerada titulo={libro.titulo} autor={libro.autor} categoria={book.categoria}
                className="transition-transform duration-200 motion-safe:group-hover:-translate-y-1" />
              <span className="mt-2 block truncate text-[13px] font-semibold group-hover:text-primary-text">{libro.titulo}</span>
              <span className="block truncate text-xs text-subtle-foreground">{libro.autor}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}

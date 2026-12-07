import { CircleAlert, RotateCw } from "lucide-react";
import { useSupervisionPrestamos } from "../hooks/useSupervisionPrestamos.js";
import { formatDueDate } from "../servicios/loans.js";
import { cn } from "../../../shared/lib/utils.js";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { Label, Select } from "../../../shared/ui/form.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";

const ESTADOS = {
  ACTIVO: { texto: "Activo", estilo: "bg-muted text-foreground" },
  VENCIDO: { texto: "Vencido", estilo: "bg-destructive-surface text-destructive-text" },
  DEVUELTO: { texto: "Devuelto", estilo: "bg-success-surface text-success-text" },
};
const VACIOS = {
  TODOS: "No hay préstamos registrados en la biblioteca.",
  ACTIVO: "No hay préstamos activos sin vencer.",
  VENCIDO: "No hay préstamos vencidos.",
  DEVUELTO: "Todavía no hay devoluciones registradas.",
};

function Fecha({ titulo, fecha, vencida = false }) {
  return (
    <div>
      <dt className="text-[13px] text-subtle-foreground">{titulo}</dt>
      <dd className={cn("m-0 mt-1 text-sm font-semibold", vencida && "text-destructive-text")}>
        {fecha ? <time dateTime={fecha}>{formatDueDate(fecha)}</time> : "Pendiente"}
      </dd>
    </div>
  );
}

function PrestamoSupervisado({ prestamo }) {
  const estado = ESTADOS[prestamo.estado];
  const vencido = prestamo.estado === "VENCIDO";
  return (
    <article aria-labelledby={`supervision-prestamo-${prestamo.id}`} className={cn(
      "rounded-[14px] border bg-card p-4 sm:p-5",
      vencido ? "border-destructive/60" : "border-border",
    )}>
      <header className="mb-4 flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0 flex-[1_1_220px]">
          <p className="m-0 text-[13px] text-subtle-foreground">Préstamo #{prestamo.id}</p>
          <h3 id={`supervision-prestamo-${prestamo.id}`} className="mt-1 mb-0 text-base font-bold break-words">{prestamo.titulo}</h3>
        </div>
        <span className={cn("inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-[13px] font-bold", estado.estilo)}>
          {vencido && <CircleAlert aria-hidden="true" className="size-4" />}
          {estado.texto}
        </span>
      </header>
      <dl className="m-0 grid min-w-0 gap-x-6 gap-y-4 sm:grid-cols-2 lg:grid-cols-[minmax(0,1.5fr)_repeat(4,minmax(0,1fr))]">
        <div className="min-w-0">
          <dt className="text-[13px] text-subtle-foreground">Estudiante</dt>
          <dd className="m-0 mt-1 text-sm">
            <span className="block font-semibold break-words">{prestamo.estudianteNombre ?? "Nombre no disponible"}</span>
            <span className="block text-[13px] text-muted-foreground">Estudiante #{prestamo.usuarioId}</span>
            {prestamo.estudianteEmail && <span className="block text-[13px] break-all text-muted-foreground">{prestamo.estudianteEmail}</span>}
          </dd>
        </div>
        <div className="min-w-0">
          <dt className="text-[13px] text-subtle-foreground">Ejemplar</dt>
          <dd className="m-0 mt-1 text-sm font-semibold break-words">{prestamo.ejemplarCodigo}</dd>
        </div>
        <Fecha titulo="Fecha de préstamo" fecha={prestamo.fechaPrestamo} />
        <Fecha titulo="Fecha de vencimiento" fecha={prestamo.fechaVencimiento} vencida={vencido} />
        <Fecha titulo="Fecha de devolución" fecha={prestamo.fechaDevolucion} />
      </dl>
    </article>
  );
}

/** US13: consulta de personal. Los permisos de entrada se reutilizan en RutaProtegida. */
export default function SupervisionPrestamosPage() {
  const { consulta, datos, cargando, error, filtrar, ordenar, irPagina, recargar } = useSupervisionPrestamos();
  const historial = consulta.estado === "DEVUELTO";

  return (
    <section aria-labelledby="supervision-titulo">
      <CabeceraPagina id="supervision-titulo" titulo="Supervisión de préstamos" acciones={
        <Button variant="outline" size="sm" disabled={cargando} onClick={recargar}>
          <RotateCw aria-hidden="true" />Actualizar
        </Button>
      }>
        <p>Consulta los préstamos de la biblioteca, los vencimientos y el historial de devoluciones.</p>
      </CabeceraPagina>

      <div className="mb-6 grid gap-4 rounded-[14px] border border-border bg-card p-4 sm:grid-cols-2 sm:p-5">
        <div className="min-w-0">
          <Label htmlFor="supervision-estado" className="mb-2">Estado del préstamo</Label>
          <Select id="supervision-estado" value={consulta.estado} onChange={(event) => filtrar(event.target.value)}>
            <option value="TODOS">Todos los estados</option>
            <option value="ACTIVO">Activos</option>
            <option value="VENCIDO">Vencidos</option>
            <option value="DEVUELTO">Historial de devoluciones</option>
          </Select>
        </div>
        <div className="min-w-0">
          <Label htmlFor="supervision-orden" className="mb-2">{historial ? "Orden por fecha de devolución" : "Orden por fecha de préstamo"}</Label>
          <Select id="supervision-orden" value={consulta.orden} onChange={(event) => ordenar(event.target.value)}>
            <option value="desc">Más recientes primero</option>
            <option value="asc">Más antiguos primero</option>
          </Select>
        </div>
      </div>

      <div aria-busy={cargando} aria-labelledby="supervision-listado-titulo">
        <h2 id="supervision-listado-titulo" className="mt-0 mb-4 text-xl font-bold">
          {historial ? "Historial de devoluciones" : "Préstamos de la biblioteca"}
        </h2>
        <p role="status" aria-live="polite" className="mb-4 text-sm text-muted-foreground empty:hidden">
          {cargando ? "Cargando préstamos…" : datos ? `${datos.totalElements} ${datos.totalElements === 1 ? "préstamo encontrado" : "préstamos encontrados"}.` : ""}
        </p>
        {error && (
          <Aviso tipo="error" className="mb-4">
            <p role="alert">{error}</p>
            <Button variant="outline" size="sm" className="mt-3" onClick={recargar}>Reintentar</Button>
          </Aviso>
        )}
        {datos && datos.content.length === 0 && (
          <p className="rounded-[14px] border border-dashed border-border px-5 py-8 text-center text-muted-foreground">{VACIOS[consulta.estado]}</p>
        )}
        {datos && datos.content.length > 0 && (
          <ul className="m-0 grid list-none gap-3 p-0">
            {datos.content.map((prestamo) => <li key={prestamo.id}><PrestamoSupervisado prestamo={prestamo} /></li>)}
          </ul>
        )}
      </div>

      {datos && datos.totalPages > 0 && (
        <nav aria-label="Paginación de préstamos" className="mt-8 flex flex-wrap items-center justify-center gap-3">
          <Button variant="outline" disabled={datos.page === 0} onClick={() => irPagina(datos.page - 1)}>Anterior</Button>
          <span className="text-sm font-semibold">Página {datos.page + 1} de {datos.totalPages}</span>
          <Button variant="outline" disabled={datos.page + 1 >= datos.totalPages} onClick={() => irPagina(datos.page + 1)}>Siguiente</Button>
        </nav>
      )}
    </section>
  );
}

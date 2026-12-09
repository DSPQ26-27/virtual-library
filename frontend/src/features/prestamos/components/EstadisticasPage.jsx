import { RotateCw } from "lucide-react";
import { usePeticion } from "../../../shared/servicios/usePeticion.js";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";
import { getResumenEstadisticas, getLibrosMasPrestados } from "../servicios/estadisticas.js";
import { TITULO_NO_DISPONIBLE } from "../servicios/loans.js";
import { cn } from "../../../shared/lib/utils.js";

const numero = new Intl.NumberFormat("es-ES");
const CONTADORES = [
  { campo: "activos", etiqueta: "Préstamos activos", ayuda: "Pendientes dentro de plazo." },
  { campo: "vencidos", etiqueta: "Préstamos vencidos", ayuda: "Pendientes con el vencimiento alcanzado." },
];

function EstadoConsulta({ estado, carga }) {
  if (estado.cargando) return <p role="status" className="text-muted-foreground">{carga}</p>;
  if (!estado.error) return null;
  return <Aviso tipo="error" className="mb-4"><p role="alert">{estado.error}</p>
    <Button variant="outline" size="sm" className="mt-3" onClick={estado.recargar}>Reintentar</Button></Aviso>;
}

export default function EstadisticasPage() {
  const resumen = usePeticion((signal) => getResumenEstadisticas({ signal }), []);
  const ranking = usePeticion((signal) => getLibrosMasPrestados({ signal }), []);
  function actualizar() { resumen.recargar(); ranking.recargar(); }

  return <section aria-labelledby="estadisticas-titulo">
    <CabeceraPagina id="estadisticas-titulo" titulo="Estadísticas" acciones={
      <Button variant="outline" size="sm" disabled={resumen.cargando || ranking.cargando} onClick={actualizar}>
        <RotateCw aria-hidden="true" />Actualizar
      </Button>
    }><p>Préstamos pendientes y libros más prestados de la biblioteca.</p></CabeceraPagina>

    <section aria-labelledby="resumen-estadisticas-titulo" aria-busy={resumen.cargando} className="mb-8">
      <h2 id="resumen-estadisticas-titulo" className="mt-0 mb-4 text-xl font-bold">Préstamos actuales</h2>
      <EstadoConsulta estado={resumen} carga="Cargando resumen de préstamos…" />
      {resumen.datos && <dl className="m-0 grid gap-4 sm:grid-cols-2">
        {CONTADORES.map(({ campo, etiqueta, ayuda }) => <div key={campo} className={cn(
          "min-w-0 rounded-[14px] border bg-card p-5", campo === "vencidos" ? "border-destructive/50" : "border-border")}>
          <dt className="text-sm font-bold text-muted-foreground">{etiqueta}</dt>
          <dd className="m-0">
            <span className={cn("my-2 block font-serif text-[clamp(2rem,6vw,3rem)] leading-tight tabular-nums [overflow-wrap:anywhere]",
              campo === "vencidos" && "text-destructive-text")}>{numero.format(resumen.datos[campo])}</span>
            <span className="block text-sm text-muted-foreground">{ayuda}</span>
          </dd>
        </div>)}
      </dl>}
    </section>

    <section aria-labelledby="ranking-estadisticas-titulo" aria-busy={ranking.cargando}>
      <h2 id="ranking-estadisticas-titulo" className="mt-0 mb-1 text-xl font-bold">Libros más prestados</h2>
      <p className="mt-0 mb-4 text-sm text-muted-foreground">Histórico de préstamos; hasta 10 libros.</p>
      <EstadoConsulta estado={ranking} carga="Cargando libros más prestados…" />
      {ranking.datos?.datosIncompletos && <Aviso role="status" className="mb-4">
        <p>Algunos títulos no están disponibles. Se muestran los recuentos registrados.</p>
      </Aviso>}
      {ranking.datos && (ranking.datos.libros.length === 0
        ? <p className="rounded-[14px] border border-dashed border-border px-5 py-8 text-center text-muted-foreground">Todavía no hay préstamos registrados para el ranking.</p>
        : <ol aria-label="Libros más prestados" className="m-0 grid list-none gap-3 p-0">
          {ranking.datos.libros.map((libro, i) => <li key={libro.libroId} className="grid min-w-0 grid-cols-[auto_minmax(0,1fr)] items-start gap-x-3 gap-y-2 rounded-[14px] border border-border bg-card p-4 sm:grid-cols-[auto_minmax(0,1fr)_auto] sm:p-5">
            <span aria-hidden="true" className="text-xl font-extrabold text-primary-text">{i + 1}.</span>
            <div className="min-w-0">
              <h3 className="m-0 text-base font-bold [overflow-wrap:anywhere]">{libro.titulo ?? TITULO_NO_DISPONIBLE}</h3>
              <p className="mt-1 mb-0 text-[13px] text-muted-foreground">Libro #{libro.libroId}</p>
            </div>
            <p className="col-start-2 m-0 min-w-0 text-sm text-muted-foreground sm:col-start-3 sm:row-start-1 sm:text-right">
              <strong className="block text-lg font-extrabold text-foreground tabular-nums [overflow-wrap:anywhere] sm:text-xl">{numero.format(libro.totalPrestamos)}</strong>
              {libro.totalPrestamos === 1 ? "préstamo" : "préstamos"}
            </p>
          </li>)}
        </ol>)}
    </section>
  </section>;
}

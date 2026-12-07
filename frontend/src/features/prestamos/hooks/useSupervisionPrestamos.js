import { useEffect, useState } from "react";
import { getSupervisedLoans } from "../servicios/supervision.js";

const TAMANO_PAGINA = 20;

/** Filtros y consulta paginada de US13; cancela respuestas antiguas al cambiar de vista. */
export function useSupervisionPrestamos() {
  const [consulta, setConsulta] = useState({ estado: "TODOS", orden: "desc", page: 0 });
  const [resultado, setResultado] = useState({ consulta: null, datos: null, error: "" });
  // La consulta identifica sus resultados: nunca se muestran filas de otro filtro mientras carga.
  const cargando = resultado.consulta !== consulta;

  useEffect(() => {
    const controller = new AbortController();
    const fechaOrden = consulta.estado === "DEVUELTO" ? "fechaDevolucion" : "fechaPrestamo";
    getSupervisedLoans({
      estado: consulta.estado,
      page: consulta.page,
      size: TAMANO_PAGINA,
      sort: `${fechaOrden},${consulta.orden}`,
      signal: controller.signal,
    }).then(
      (datos) => {
        if (controller.signal.aborted) return;
        // Una devolución puede reducir la lista mientras el personal navega por ella.
        if (consulta.page > 0 && consulta.page >= datos.totalPages) {
          setConsulta((actual) => actual === consulta ? { ...actual, page: Math.max(0, datos.totalPages - 1) } : actual);
          return;
        }
        setResultado({ consulta, datos, error: "" });
      },
      (error) => {
        if (controller.signal.aborted || error.status === 401) return;
        setResultado({ consulta, datos: null, error: error.message || "No se han podido cargar los préstamos." });
      },
    );
    return () => controller.abort();
  }, [consulta]);

  return {
    consulta,
    cargando,
    datos: cargando ? null : resultado.datos,
    error: cargando ? "" : resultado.error,
    filtrar: (estado) => setConsulta((actual) => ({ ...actual, estado, page: 0 })),
    ordenar: (orden) => setConsulta((actual) => ({ ...actual, orden, page: 0 })),
    irPagina: (page) => setConsulta((actual) => ({ ...actual, page })),
    recargar: () => setConsulta((actual) => ({ ...actual })),
  };
}

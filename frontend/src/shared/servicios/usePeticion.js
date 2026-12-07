import { useCallback, useEffect, useState } from "react";

/**
 * Estado de carga uniforme para pantallas que leen datos (#109).
 * cargar(signal) es la llamada al servicio; se repite cuando cambian deps o al llamar a recargar().
 * Devuelve { datos, error, cargando, recargar }. Al desmontar o cambiar deps, cancela la petición anterior.
 * Con conservarDatos, al recargar se siguen mostrando los datos anteriores mientras llegan los nuevos.
 */
export function usePeticion(cargar, deps, { conservarDatos = false } = {}) {
  const [estado, setEstado] = useState({ datos: null, error: "", cargando: true });
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setEstado((actual) => ({ datos: conservarDatos ? actual.datos : null, error: "", cargando: true }));
    cargar(controller.signal).then(
      (datos) => {
        if (!controller.signal.aborted) setEstado({ datos, error: "", cargando: false });
      },
      (error) => {
        // Cancelada, o 401: el cliente HTTP ya ha cerrado la sesión y la ruta lleva al login.
        if (controller.signal.aborted || error.status === 401) return;
        setEstado({ datos: null, error: error.message, cargando: false });
      },
    );
    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, revision]);

  const recargar = useCallback(() => setRevision((actual) => actual + 1), []);
  return { ...estado, recargar };
}

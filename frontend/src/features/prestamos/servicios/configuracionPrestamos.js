import { ApiError, peticion } from "../../../shared/servicios/http.js";

/** US18: límites de cada regla, los mismos que valida el backend (#154). */
export const LIMITES = {
  diasPrestamo: { min: 1, max: 365, etiqueta: "Días de préstamo" },
  maxPrestamosActivos: { min: 1, max: 20, etiqueta: "Préstamos activos a la vez" },
  maxRenovaciones: { min: 0, max: 10, etiqueta: "Renovaciones por préstamo" },
};
export const CAMPOS = Object.keys(LIMITES);

const RUTA = "/admin/configuracion-prestamos";
const OPCIONES = {
  esperado: 200,
  mensajes: {
    400: "Revisa los valores de la configuración.",
    403: "Solo administradores pueden configurar las reglas de préstamo.",
    otro: "No se ha podido completar la operación con la configuración de préstamos.",
  },
};

/** Errores de validación por campo ({} si todo es correcto). Se usa en el formulario y antes de enviar. */
export function erroresConfiguracion(datos) {
  const errores = {};
  for (const [campo, { min, max }] of Object.entries(LIMITES)) {
    const valor = datos?.[campo];
    if (!Number.isSafeInteger(valor)) errores[campo] = "Escribe un número entero.";
    else if (valor < min || valor > max) errores[campo] = `Debe estar entre ${min} y ${max}.`;
  }
  return errores;
}

const esConfiguracion = (c) => Boolean(c) && Object.keys(erroresConfiguracion(c)).length === 0 &&
  (c.actualizadoPorId == null || Number.isSafeInteger(c.actualizadoPorId)) &&
  typeof c.actualizadoEn === "string" && c.actualizadoEn.length > 0;

/** GET /api/admin/configuracion-prestamos: reglas vigentes y quién y cuándo las cambió. */
export function getConfiguracion({ signal } = {}) {
  return peticion(RUTA, { ...OPCIONES, signal, valido: esConfiguracion });
}

/** PUT /api/admin/configuracion-prestamos (con token CSRF): guarda las tres reglas. */
export function guardarConfiguracion(datos, { signal } = {}) {
  if (Object.keys(erroresConfiguracion(datos)).length) {
    return Promise.reject(new ApiError(OPCIONES.mensajes[400], { fieldErrors: erroresConfiguracion(datos) }));
  }
  const cuerpo = Object.fromEntries(CAMPOS.map((campo) => [campo, datos[campo]]));
  return peticion(RUTA, {
    ...OPCIONES, signal, method: "PUT", data: cuerpo,
    valido: (c) => esConfiguracion(c) && CAMPOS.every((campo) => c[campo] === cuerpo[campo]),
  });
}

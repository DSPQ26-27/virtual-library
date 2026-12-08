import { ApiError, peticion } from "../../../shared/servicios/http.js";

export const ROLES_USUARIO = { STUDENT: "Estudiante", LIBRARIAN: "Bibliotecario", ADMIN: "Administrador" };
const BASE = "/usuarios/admin";
const OPCIONES = {
  esperado: 200,
  mensajes: {
    400: "Revisa los datos de la cuenta o la búsqueda.",
    403: "No se ha podido autorizar la operación. Se requiere una cuenta de administrador activa y una solicitud válida.",
    404: "El usuario no existe.",
    409: "No puedes desactivar tu cuenta ni quitarte el rol de administrador.",
    otro: "No se ha podido completar la gestión de usuarios.",
  },
};
const idValido = (id) => Number.isSafeInteger(id) && id > 0;
const textoValido = (texto) => typeof texto === "string" && texto.trim().length > 0;
const esCuenta = (u) => u && idValido(u.id) && textoValido(u.nombre) && textoValido(u.email) &&
  Object.hasOwn(ROLES_USUARIO, u.rol) && typeof u.activo === "boolean";

/** US17: búsqueda paginada a través del cliente común del Gateway. */
export async function getUsuarios({ q = "", page = 0, size = 20, signal } = {}) {
  if (typeof q !== "string" || q.length > 254 || !Number.isSafeInteger(page) || page < 0 ||
      !Number.isSafeInteger(size) || size < 1 || size > 100 || page * size > 2147483647)
    throw new ApiError("La búsqueda o la paginación no son válidas.");
  return peticion(`${BASE}?${new URLSearchParams({ q: q.trim(), page, size })}`, {
    ...OPCIONES, signal,
    valido: (p) => p && Array.isArray(p.content) && p.content.every(esCuenta) &&
      new Set(p.content.map((u) => u.id)).size === p.content.length && p.page === page && p.size === size &&
      Number.isSafeInteger(p.totalElements) && p.totalElements >= 0 &&
      p.totalPages === Math.ceil(p.totalElements / size) &&
      p.content.length <= size && p.content.length <= p.totalElements,
  });
}

function cambiar(id, campo, valor, { signal } = {}) {
  if (!idValido(id) || (campo === "activo" ? typeof valor !== "boolean" : !Object.hasOwn(ROLES_USUARIO, valor)))
    return Promise.reject(new ApiError("Los datos de la cuenta no son válidos."));
  return peticion(`${BASE}/${id}/${campo}`, {
    ...OPCIONES, signal, method: "PATCH", data: { [campo]: valor },
    valido: (u) => esCuenta(u) && u.id === id && u[campo] === valor,
  });
}

export const setUsuarioActivo = (id, activo, opciones) => cambiar(id, "activo", activo, opciones);
export const setUsuarioRol = (id, rol, opciones) => cambiar(id, "rol", rol, opciones);

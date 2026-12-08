import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import App from "../../src/app/App.jsx";
import { AuthContext } from "../../src/features/usuarios/sesion/AuthContext.js";
import { getUsuarios, setUsuarioActivo, setUsuarioRol } from "../../src/features/usuarios/servicios/administracion.js";

vi.mock("../../src/features/usuarios/servicios/administracion.js", async (original) => ({
  ...await original(), getUsuarios: vi.fn(), setUsuarioActivo: vi.fn(), setUsuarioRol: vi.fn(),
}));
const admin = { id: 1, nombre: "Ana Admin", email: "ana@example.com", rol: "ADMIN", activo: true };
const alumno = { id: 2, nombre: "Beto Estudiante", email: "beto@example.com", rol: "STUDENT", activo: true };
const inactiva = { id: 3, nombre: "Celia Biblioteca", email: "celia@example.com", rol: "LIBRARIAN", activo: false };
const pagina = (content = [admin, alumno, inactiva], extra = {}) => ({
  content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0, ...extra,
});
function abrir({ roles = ["ADMIN"], status = "ready", user } = {}) {
  return render(<AuthContext.Provider value={{ user: user === undefined ? { ...admin, roles } : user, status, busy: false, logout: vi.fn() }}>
    <MemoryRouter initialEntries={["/admin/usuarios"]}><App /></MemoryRouter>
  </AuthContext.Provider>);
}
beforeEach(() => { vi.resetAllMocks(); getUsuarios.mockResolvedValue(pagina()); });

it("muestra el enlace para ADMIN y lista cuentas con correo, rol y estado", async () => {
  abrir();
  expect(within(screen.getByRole("navigation", { name: "Navegación principal" }))
    .getByRole("link", { name: "Administración de usuarios" })).toHaveAttribute("href", "/admin/usuarios");
  const fila = await screen.findByRole("article", { name: inactiva.nombre });
  expect(within(fila).getByText(inactiva.email)).toBeVisible();
  expect(within(fila).getByText("Rol actual: Bibliotecario")).toBeVisible();
  expect(within(fila).getByText("Desactivada")).toBeVisible();
  expect(screen.getByText("3 usuarios encontrados.")).toBeVisible();
});

it.each(["STUDENT", "LIBRARIAN"])("impide a %s entrar por URL y oculta el enlace", (rol) => {
  abrir({ roles: [rol] });
  expect(screen.getByRole("alert")).toHaveTextContent("Solo administradores pueden gestionar las cuentas");
  expect(screen.queryByRole("link", { name: "Administración de usuarios" })).not.toBeInTheDocument();
  expect(getUsuarios).not.toHaveBeenCalled();
});

it("espera a comprobar la sesión y no solicita datos", () => {
  abrir({ status: "checking", user: null });
  expect(screen.getByText("Comprobando sesión…")).toBeVisible();
  expect(getUsuarios).not.toHaveBeenCalled();
});

it("sin sesión redirige al formulario de acceso", () => {
  abrir({ user: null });
  expect(screen.getByLabelText(/^Correo/)).toBeVisible();
  expect(getUsuarios).not.toHaveBeenCalled();
});

it("muestra carga antes del resultado vacío", async () => {
  let resolver;
  getUsuarios.mockReturnValue(new Promise((resolve) => { resolver = resolve; }));
  abrir();
  expect(screen.getByText("Cargando usuarios…")).toBeVisible();
  expect(screen.getByRole("button", { name: "Actualizar" })).toBeDisabled();
  expect(screen.queryByText("No hay usuarios registrados.")).not.toBeInTheDocument();
  await act(async () => resolver(pagina([])));
  expect(screen.getByText("No hay usuarios registrados.")).toBeVisible();
});

it("busca, pagina, vuelve al inicio con otra búsqueda y permite limpiarla", async () => {
  getUsuarios.mockImplementation(async ({ q, page }) => pagina([alumno], q ? {} : { page, totalElements: 21, totalPages: 2 }));
  const user = userEvent.setup(); abrir();
  await screen.findByText("Página 1 de 2");
  await user.click(screen.getByRole("button", { name: "Siguiente" }));
  expect(await screen.findByText("Página 2 de 2")).toBeVisible();
  expect(screen.getByRole("button", { name: "Siguiente" })).toBeDisabled();
  await user.type(screen.getByLabelText("Buscar por nombre o correo"), " beto ");
  await user.click(screen.getByRole("button", { name: "Buscar" }));
  expect(await screen.findByText("Página 1 de 1")).toBeVisible();
  expect(getUsuarios).toHaveBeenLastCalledWith(expect.objectContaining({ q: "beto", page: 0 }));
  await user.click(screen.getByRole("button", { name: "Limpiar búsqueda" }));
  expect(await screen.findByText("Página 1 de 2")).toBeVisible();
  expect(screen.getByLabelText("Buscar por nombre o correo")).toHaveValue("");
  expect(getUsuarios).toHaveBeenLastCalledWith(expect.objectContaining({ q: "", page: 0 }));
});

it("explica una búsqueda sin resultados y permite reintentar un error de carga", async () => {
  getUsuarios.mockRejectedValueOnce(new Error("Servicio no disponible")).mockResolvedValue(pagina([]));
  const user = userEvent.setup(); abrir();
  expect(await screen.findByRole("alert")).toHaveTextContent("Servicio no disponible");
  expect(screen.queryByText("No hay usuarios registrados.")).not.toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Reintentar" }));
  await screen.findByText("No hay usuarios registrados.");
  await user.type(screen.getByLabelText("Buscar por nombre o correo"), "ausente");
  await user.click(screen.getByRole("button", { name: "Buscar" }));
  expect(await screen.findByText("No hay usuarios que coincidan con la búsqueda.")).toBeVisible();
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
});

it("deshabilita las modificaciones de la cuenta propia", async () => {
  abrir();
  const fila = within(await screen.findByRole("article", { name: admin.nombre }));
  expect(fila.getByText(/Tu cuenta: no puedes desactivarte/)).toBeVisible();
  expect(fila.getByLabelText(`Rol de ${admin.nombre}`)).toBeDisabled();
  expect(fila.getByRole("button", { name: "Guardar rol" })).toBeDisabled();
  expect(fila.getByRole("button", { name: `Desactivar cuenta de ${admin.nombre}` })).toBeDisabled();
  expect(setUsuarioActivo).not.toHaveBeenCalled(); expect(setUsuarioRol).not.toHaveBeenCalled();
});

it.each([[alumno, "Desactivar", "desactivar"], [inactiva, "Activar", "activar"]])(
  "%s exige confirmación para %s y cancelar no envía cambios", async (cuenta, accion, verbo) => {
    getUsuarios.mockResolvedValue(pagina([cuenta]));
    setUsuarioActivo.mockResolvedValue({ ...cuenta, activo: !cuenta.activo });
    const user = userEvent.setup(); abrir();
    await screen.findByRole("article", { name: cuenta.nombre });
    await user.click(screen.getByRole("button", { name: `${accion} cuenta de ${cuenta.nombre}` }));
    expect(screen.getByRole("group", { name: `Confirmar ${verbo} cuenta de ${cuenta.nombre}` })).toBeVisible();
    expect(setUsuarioActivo).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: "Cancelar" }));
    expect(setUsuarioActivo).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: `${accion} cuenta de ${cuenta.nombre}` }));
    getUsuarios.mockResolvedValue(pagina([{ ...cuenta, activo: !cuenta.activo }]));
    await user.click(screen.getByRole("button", { name: `Sí, ${verbo}` }));
    expect(setUsuarioActivo).toHaveBeenCalledExactlyOnceWith(cuenta.id, !cuenta.activo, expect.objectContaining({ signal: expect.any(AbortSignal) }));
    expect(await screen.findByText(`Cuenta de «${cuenta.nombre}» ${cuenta.activo ? "desactivada" : "activada"}.`)).toBeVisible();
    const fila = within(await screen.findByRole("article", { name: cuenta.nombre }));
    expect(fila.getByText(cuenta.activo ? "Desactivada" : "Activa")).toBeVisible();
  },
);

it("guarda el rol seleccionado y vuelve a consultar el estado confirmado por el servidor", async () => {
  setUsuarioRol.mockResolvedValue({ ...alumno, rol: "LIBRARIAN" });
  const user = userEvent.setup(); abrir();
  const fila = within(await screen.findByRole("article", { name: alumno.nombre }));
  await user.selectOptions(fila.getByLabelText(`Rol de ${alumno.nombre}`), "LIBRARIAN");
  expect(setUsuarioRol).not.toHaveBeenCalled();
  getUsuarios.mockResolvedValue(pagina([{ ...alumno, rol: "LIBRARIAN" }]));
  await user.click(fila.getByRole("button", { name: "Guardar rol" }));
  expect(setUsuarioRol).toHaveBeenCalledExactlyOnceWith(alumno.id, "LIBRARIAN", expect.objectContaining({ signal: expect.any(AbortSignal) }));
  expect(await screen.findByText(`Rol de «${alumno.nombre}» actualizado a Bibliotecario.`)).toBeVisible();
  expect(await screen.findByText("Rol actual: Bibliotecario")).toBeVisible();
});

it("informa de un rechazo del servidor sin anunciar éxito ni alterar la cuenta", async () => {
  setUsuarioActivo.mockRejectedValue(Object.assign(new Error("Ya no tienes permisos de administrador."), { status: 403 }));
  const user = userEvent.setup(); abrir();
  await screen.findByRole("article", { name: alumno.nombre });
  await user.click(screen.getByRole("button", { name: `Desactivar cuenta de ${alumno.nombre}` }));
  await user.click(screen.getByRole("button", { name: "Sí, desactivar" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("Ya no tienes permisos de administrador.");
  expect(within(screen.getByRole("article", { name: alumno.nombre })).getByText("Activa")).toBeVisible();
  expect(screen.queryByText(/Cuenta de «Beto Estudiante» desactivada/)).not.toBeInTheDocument();
});

it("bloquea acciones simultáneas y envía una sola escritura ante un doble clic", async () => {
  let resolver;
  setUsuarioRol.mockReturnValue(new Promise((resolve) => { resolver = resolve; }));
  const user = userEvent.setup(); abrir();
  const fila = within(await screen.findByRole("article", { name: alumno.nombre }));
  await user.selectOptions(fila.getByLabelText(`Rol de ${alumno.nombre}`), "ADMIN");
  await user.dblClick(fila.getByRole("button", { name: "Guardar rol" }));
  expect(setUsuarioRol).toHaveBeenCalledTimes(1);
  expect(screen.getByText("Guardando cambios…")).toBeVisible();
  expect(screen.getByLabelText("Buscar por nombre o correo")).toBeDisabled();
  expect(screen.getByLabelText(`Rol de ${inactiva.nombre}`)).toBeDisabled();
  await act(async () => resolver({ ...alumno, rol: "ADMIN" }));
});

it("cancela consultas anteriores y descarta respuestas que llegan fuera de orden", async () => {
  let resolverAntigua;
  getUsuarios.mockResolvedValueOnce(pagina()).mockReturnValueOnce(new Promise((resolve) => { resolverAntigua = resolve; }))
    .mockResolvedValueOnce(pagina([inactiva]));
  const user = userEvent.setup(); abrir();
  await screen.findByRole("article", { name: alumno.nombre });
  const campo = screen.getByLabelText("Buscar por nombre o correo");
  await user.type(campo, "beto"); await user.click(screen.getByRole("button", { name: "Buscar" }));
  const señal = getUsuarios.mock.calls[1][0].signal;
  await user.clear(campo); await user.type(campo, "celia"); await user.click(screen.getByRole("button", { name: "Buscar" }));
  await screen.findByRole("article", { name: inactiva.nombre });
  expect(señal.aborted).toBe(true);
  await act(async () => resolverAntigua(pagina([alumno])));
  expect(screen.queryByRole("article", { name: alumno.nombre })).not.toBeInTheDocument();
});

it("al salir cancela la escritura pendiente y no recarga una pantalla desmontada", async () => {
  let resolver;
  setUsuarioRol.mockReturnValue(new Promise((resolve) => { resolver = resolve; }));
  const user = userEvent.setup(); const vista = abrir();
  const fila = within(await screen.findByRole("article", { name: alumno.nombre }));
  await user.selectOptions(fila.getByLabelText(`Rol de ${alumno.nombre}`), "ADMIN");
  await user.click(fila.getByRole("button", { name: "Guardar rol" }));
  const señal = setUsuarioRol.mock.calls[0][2].signal;
  vista.unmount(); expect(señal.aborted).toBe(true);
  await act(async () => resolver({ ...alumno, rol: "ADMIN" }));
  await waitFor(() => expect(getUsuarios).toHaveBeenCalledTimes(1));
});

import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import App from "../../src/app/App.jsx";
import { AuthContext } from "../../src/features/usuarios/sesion/AuthContext.js";
import { getAvisos, marcarAvisoLeido, marcarTodosAvisosLeidos, notificarCambioAvisos } from "../../src/features/prestamos/servicios/avisos.js";

vi.mock("../../src/features/prestamos/servicios/avisos.js", async (original) => ({
  ...await original(), getAvisos: vi.fn(), marcarAvisoLeido: vi.fn(), marcarTodosAvisosLeidos: vi.fn(),
}));
const tipos = ["PRESTAMO_REALIZADO", "VENCIMIENTO_PROXIMO", "DEVOLUCION_REALIZADA", "RESERVA_DISPONIBLE"];
const lista = tipos.map((tipo, i) => ({ id: i + 1, prestamoId: 10, tipo, mensaje: `Mensaje personal ${i + 1}`, fecha: "2026-12-09T10:30:00", leido: i === 0 }));
function vista({ id = 1, roles = ["STUDENT"], status = "ready", user } = {}) {
  return <AuthContext.Provider value={{ user: user === undefined ? { id, nombre: "Estudiante", roles } : user, status, busy: false, logout: vi.fn() }}>
    <MemoryRouter initialEntries={["/mis-avisos"]}><App /></MemoryRouter>
  </AuthContext.Provider>;
}
const contador = (n) => screen.getByRole("link", { name: `Mis avisos, ${n} sin leer` });
beforeEach(() => { vi.resetAllMocks(); getAvisos.mockResolvedValue(lista); });

it("comparte una consulta entre contador y lista y muestra los cuatro eventos", async () => {
  render(vista());
  expect(await screen.findByText("Mensaje personal 4")).toBeVisible();
  expect(contador(3)).toHaveAttribute("href", "/mis-avisos");
  for (const titulo of ["Préstamo realizado", "Próximo vencimiento", "Devolución registrada", "Reserva disponible"])
    expect(screen.getByRole("heading", { name: titulo })).toBeVisible();
  expect(screen.getAllByRole("article")).toHaveLength(4);
  expect(screen.getAllByText(/9 dic 2026/)).toHaveLength(4);
  expect(getAvisos).toHaveBeenCalledTimes(1);
});

it.each(["LIBRARIAN", "ADMIN"])("%s no ve el contador ni puede entrar por URL", (rol) => {
  render(vista({ roles: [rol] }));
  expect(screen.getByRole("alert")).toHaveTextContent("solo está disponible para estudiantes");
  expect(screen.queryByRole("link", { name: /^Mis avisos/ })).not.toBeInTheDocument();
  expect(getAvisos).not.toHaveBeenCalled();
});

it("espera a comprobar la sesión sin consultar avisos", () => {
  render(vista({ user: null, status: "checking" }));
  expect(screen.getByText("Comprobando sesión…")).toBeVisible(); expect(getAvisos).not.toHaveBeenCalled();
});

it("sin sesión redirige al acceso y no consulta avisos", () => {
  render(vista({ user: null }));
  expect(screen.getByLabelText(/^Correo/)).toBeVisible(); expect(getAvisos).not.toHaveBeenCalled();
});

it("no presenta una carga pendiente como cero avisos o una lista vacía", async () => {
  let resolver; getAvisos.mockReturnValue(new Promise((resolve) => { resolver = resolve; }));
  render(vista());
  expect(screen.getByText("Cargando avisos…")).toBeVisible();
  expect(screen.getByRole("link", { name: "Mis avisos, cargando" })).toBeVisible();
  expect(screen.queryByText("Todavía no tienes avisos.")).not.toBeInTheDocument();
  await act(async () => resolver([]));
  expect(screen.getByText("Todavía no tienes avisos.")).toBeVisible(); expect(contador(0)).toBeVisible();
  expect(screen.getByRole("button", { name: "Marcar todos como leídos" })).toBeDisabled();
});

it("marca uno y sincroniza la lista y el número de no leídos", async () => {
  marcarAvisoLeido.mockResolvedValue(null);
  const user = userEvent.setup(); render(vista());
  const fila = await screen.findByRole("article", { name: "Próximo vencimiento" });
  getAvisos.mockResolvedValue(lista.map((a) => a.id === 2 ? { ...a, leido: true } : a));
  await user.click(within(fila).getByRole("button", { name: "Marcar como leído" }));
  expect(marcarAvisoLeido).toHaveBeenCalledWith(2, expect.objectContaining({ signal: expect.any(AbortSignal) }));
  expect(await screen.findByText("Aviso marcado como leído.")).toBeVisible();
  await waitFor(() => expect(contador(2)).toBeVisible());
  expect(within(screen.getByRole("article", { name: "Próximo vencimiento" })).getByText("Leído")).toBeVisible();
});

it("marca todos y deja el contador a cero sin eliminar el historial", async () => {
  marcarTodosAvisosLeidos.mockResolvedValue(null);
  const user = userEvent.setup(); render(vista()); await screen.findByText("Mensaje personal 4");
  getAvisos.mockResolvedValue(lista.map((a) => ({ ...a, leido: true })));
  await user.click(screen.getByRole("button", { name: "Marcar todos como leídos" }));
  await waitFor(() => expect(contador(0)).toBeVisible());
  expect(screen.getAllByRole("article")).toHaveLength(4);
  expect(screen.queryByRole("button", { name: "Marcar como leído" })).not.toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Marcar todos como leídos" })).toBeDisabled();
});

it("un fallo al marcar conserva los avisos no leídos y no anuncia éxito", async () => {
  marcarAvisoLeido.mockRejectedValue(new Error("No se ha podido guardar."));
  const user = userEvent.setup(); render(vista());
  const fila = await screen.findByRole("article", { name: "Reserva disponible" });
  await user.click(within(fila).getByRole("button", { name: "Marcar como leído" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("No se ha podido guardar.");
  expect(contador(3)).toBeVisible(); expect(within(fila).getByText("No leído")).toBeVisible();
  expect(screen.queryByText("Aviso marcado como leído.")).not.toBeInTheDocument();
});

it("un error de consulta no se muestra como vacío y permite reintentar", async () => {
  getAvisos.mockRejectedValueOnce(new Error("Servicio no disponible")).mockResolvedValueOnce([]);
  const user = userEvent.setup(); render(vista());
  expect(await screen.findByRole("alert")).toHaveTextContent("Servicio no disponible");
  expect(screen.getByRole("link", { name: "Mis avisos, no disponibles" })).toBeVisible();
  expect(screen.queryByText("Todavía no tienes avisos.")).not.toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Reintentar" }));
  expect(await screen.findByText("Todavía no tienes avisos.")).toBeVisible(); expect(contador(0)).toBeVisible();
});

it("un evento de préstamo refresca el contador sin navegación", async () => {
  render(vista()); await screen.findByText("Mensaje personal 4");
  getAvisos.mockResolvedValue([...lista, { ...lista[0], id: 5, mensaje: "Nuevo préstamo", leido: false }]);
  await act(async () => notificarCambioAvisos());
  expect(await screen.findByText("Nuevo préstamo")).toBeVisible(); expect(contador(4)).toBeVisible();
});

it("revisa los avisos cada 30 segundos y al recuperar el foco", async () => {
  const intervalos = vi.spyOn(globalThis, "setInterval");
  try {
    render(vista()); await screen.findByText("Mensaje personal 4");
    const revisar = intervalos.mock.calls.find(([, tiempo]) => tiempo === 30_000)[0];
    getAvisos.mockResolvedValue([{ ...lista[0], leido: false }]);
    await act(async () => revisar()); expect(contador(1)).toBeVisible();
    await act(async () => window.dispatchEvent(new Event("focus")));
    expect(getAvisos).toHaveBeenCalledTimes(3);
  } finally { intervalos.mockRestore(); }
});

it("al cambiar de cuenta limpia los datos y descarta respuestas del estudiante anterior", async () => {
  let antigua, nueva;
  getAvisos.mockResolvedValueOnce(lista).mockReturnValueOnce(new Promise((resolve) => { antigua = resolve; }))
    .mockReturnValueOnce(new Promise((resolve) => { nueva = resolve; }));
  const app = render(vista()); await screen.findByText("Mensaje personal 4");
  act(() => notificarCambioAvisos());
  const señal = getAvisos.mock.calls[1][0].signal;
  app.rerender(vista({ id: 2 }));
  expect(señal.aborted).toBe(true); expect(screen.queryByText("Mensaje personal 4")).not.toBeInTheDocument();
  await act(async () => nueva([{ ...lista[0], id: 9, mensaje: "Aviso de otra cuenta", leido: false }]));
  await act(async () => antigua(lista));
  expect(screen.getByText("Aviso de otra cuenta")).toBeVisible();
  expect(screen.queryByText("Mensaje personal 4")).not.toBeInTheDocument(); expect(contador(1)).toBeVisible();
});

it("bloquea un doble clic y cancela las escrituras al desmontar", async () => {
  let resolver; marcarAvisoLeido.mockReturnValue(new Promise((resolve) => { resolver = resolve; }));
  const user = userEvent.setup(); const app = render(vista());
  const fila = await screen.findByRole("article", { name: "Próximo vencimiento" });
  await user.dblClick(within(fila).getByRole("button", { name: "Marcar como leído" }));
  expect(marcarAvisoLeido).toHaveBeenCalledTimes(1);
  expect(screen.getByRole("button", { name: "Marcar todos como leídos" })).toBeDisabled();
  const señal = marcarAvisoLeido.mock.calls[0][1].signal; app.unmount(); expect(señal.aborted).toBe(true);
  await act(async () => resolver(null)); expect(getAvisos).toHaveBeenCalledTimes(1);
});

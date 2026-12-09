import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import App from "../../src/app/App.jsx";
import { AuthContext } from "../../src/features/usuarios/sesion/AuthContext.js";
import { getResumenEstadisticas, getLibrosMasPrestados } from "../../src/features/prestamos/servicios/estadisticas.js";

vi.mock("../../src/features/prestamos/servicios/estadisticas.js", () => ({ getResumenEstadisticas: vi.fn(), getLibrosMasPrestados: vi.fn() }));
vi.mock("../../src/features/prestamos/servicios/avisos.js", async (original) => ({ ...await original(), getAvisos: vi.fn().mockResolvedValue([]) }));
const resumen = { activos: 12, vencidos: 3 };
const ranking = { libros: [{ libroId: 7, titulo: "Primer libro", totalPrestamos: 20 },
  { libroId: 3, titulo: "Segundo libro", totalPrestamos: 1 }], datosIncompletos: false };
const region = (nombre) => screen.getByRole("region", { name: nombre });
function vista({ roles = ["LIBRARIAN"], status = "ready", user, id = 1 } = {}) {
  return <AuthContext.Provider value={{ user: user === undefined ? { id, nombre: "Personal", roles } : user, status, busy: false, logout: vi.fn() }}>
    <MemoryRouter initialEntries={["/admin/estadisticas"]}><App /></MemoryRouter>
  </AuthContext.Provider>;
}
beforeEach(() => {
  vi.clearAllMocks(); getResumenEstadisticas.mockReset().mockResolvedValue(resumen);
  getLibrosMasPrestados.mockReset().mockResolvedValue(ranking);
});

it.each(["LIBRARIAN", "ADMIN"])("%s ve la sección, su enlace y las estadísticas de ambos endpoints", async (rol) => {
  render(vista({ roles: [rol] }));
  expect(screen.getByRole("link", { name: "Estadísticas", exact: true })).toHaveAttribute("href", "/admin/estadisticas");
  expect(await screen.findByText("Primer libro")).toBeVisible();
  const actuales = region("Préstamos actuales");
  expect(within(actuales).getByText("12")).toBeVisible(); expect(within(actuales).getByText("3")).toHaveClass("text-destructive-text");
  const lista = screen.getByRole("list", { name: "Libros más prestados" });
  expect(within(lista).getAllByRole("heading").map(h => h.textContent)).toEqual(["Primer libro", "Segundo libro"]);
  expect(within(lista).getByText("20")).toBeVisible(); expect(within(lista).getByText("préstamo", { exact: true })).toBeVisible();
  expect(getResumenEstadisticas).toHaveBeenCalledTimes(1); expect(getLibrosMasPrestados).toHaveBeenCalledTimes(1);
});

it.each(["STUDENT", "OTHER"])("%s no ve el enlace ni puede cargar las estadísticas por URL", (rol) => {
  render(vista({ roles: [rol] }));
  expect(screen.getByRole("alert")).toHaveTextContent("Solo bibliotecarios y administradores pueden consultar las estadísticas.");
  expect(screen.queryByRole("link", { name: "Estadísticas", exact: true })).not.toBeInTheDocument();
  expect(getResumenEstadisticas).not.toHaveBeenCalled(); expect(getLibrosMasPrestados).not.toHaveBeenCalled();
});

it("espera a comprobar la sesión sin consultar datos", () => {
  render(vista({ status: "checking", user: null }));
  expect(screen.getByText("Comprobando sesión…")).toBeVisible();
  expect(getResumenEstadisticas).not.toHaveBeenCalled(); expect(getLibrosMasPrestados).not.toHaveBeenCalled();
});

it("sin sesión redirige al acceso y no consulta datos", () => {
  render(vista({ user: null }));
  expect(screen.getByLabelText(/^Correo/)).toBeVisible();
  expect(getResumenEstadisticas).not.toHaveBeenCalled(); expect(getLibrosMasPrestados).not.toHaveBeenCalled();
});

it("distingue la carga inicial de los ceros y del ranking vacío", async () => {
  let resolverResumen, resolverRanking;
  getResumenEstadisticas.mockReturnValue(new Promise(resolve => { resolverResumen = resolve; }));
  getLibrosMasPrestados.mockReturnValue(new Promise(resolve => { resolverRanking = resolve; }));
  render(vista());
  expect(screen.getByText("Cargando resumen de préstamos…")).toBeVisible();
  expect(screen.getByText("Cargando libros más prestados…")).toBeVisible();
  expect(screen.queryByText("0")).not.toBeInTheDocument(); expect(screen.queryByText(/Todavía no hay préstamos/)).not.toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Actualizar" })).toBeDisabled();
  await act(async () => resolverResumen({ activos: 0, vencidos: 0 }));
  expect(within(region("Préstamos actuales")).getAllByText("0")).toHaveLength(2);
  expect(screen.getByText("Cargando libros más prestados…")).toBeVisible();
  await act(async () => resolverRanking({ libros: [], datosIncompletos: false }));
  expect(screen.getByText("Todavía no hay préstamos registrados para el ranking.")).toBeVisible();
  expect(screen.getByRole("button", { name: "Actualizar" })).toBeEnabled();
});

it("un fallo del ranking conserva los contadores y permite reintentar solo esa consulta", async () => {
  getLibrosMasPrestados.mockRejectedValueOnce(new Error("Ranking no disponible"));
  const user = userEvent.setup(); render(vista());
  expect(await screen.findByRole("alert")).toHaveTextContent("Ranking no disponible");
  expect(within(region("Préstamos actuales")).getByText("12")).toBeVisible();
  expect(screen.queryByText(/Todavía no hay préstamos/)).not.toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Reintentar" }));
  expect(await screen.findByText("Primer libro")).toBeVisible();
  expect(getResumenEstadisticas).toHaveBeenCalledTimes(1); expect(getLibrosMasPrestados).toHaveBeenCalledTimes(2);
});

it("un fallo del resumen mantiene el ranking y permite recuperar los contadores", async () => {
  getResumenEstadisticas.mockRejectedValueOnce(new Error("Resumen no disponible"));
  const user = userEvent.setup(); render(vista());
  expect(await screen.findByRole("alert")).toHaveTextContent("Resumen no disponible");
  expect(screen.getByText("Primer libro")).toBeVisible(); expect(screen.queryByText("0")).not.toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Reintentar" }));
  await waitFor(() => expect(within(region("Préstamos actuales")).getByText("12")).toBeVisible());
  expect(getLibrosMasPrestados).toHaveBeenCalledTimes(1);
});

it("muestra títulos ausentes con su identificador y conserva el número de préstamos", async () => {
  getLibrosMasPrestados.mockResolvedValue({ libros: [{ libroId: 9, titulo: null, totalPrestamos: 45 }], datosIncompletos: true });
  render(vista());
  expect(await screen.findByText("Título no disponible")).toBeVisible(); expect(screen.getByText("Libro #9")).toBeVisible();
  expect(screen.getByText("45")).toBeVisible(); expect(screen.getByText(/Algunos títulos no están disponibles/)).toBeVisible();
});

it("Actualizar vuelve a consultar ambos endpoints sin mostrar valores anteriores como actuales", async () => {
  const user = userEvent.setup(); render(vista()); await screen.findByText("Primer libro");
  getResumenEstadisticas.mockResolvedValue({ activos: 5, vencidos: 0 });
  getLibrosMasPrestados.mockResolvedValue({ libros: [], datosIncompletos: false });
  await user.click(screen.getByRole("button", { name: "Actualizar" }));
  expect(await screen.findByText("Todavía no hay préstamos registrados para el ranking.")).toBeVisible();
  expect(within(region("Préstamos actuales")).getByText("5")).toBeVisible();
  expect(getResumenEstadisticas).toHaveBeenCalledTimes(2); expect(getLibrosMasPrestados).toHaveBeenCalledTimes(2);
  expect(screen.queryByText("Primer libro")).not.toBeInTheDocument();
});

it("al cambiar de cuenta cancela consultas anteriores y descarta sus respuestas tardías", async () => {
  let antigua;
  getResumenEstadisticas.mockReturnValueOnce(new Promise(resolve => { antigua = resolve; })).mockResolvedValueOnce({ activos: 7, vencidos: 1 });
  const app = render(vista()); await screen.findByText("Primer libro");
  const señal = getResumenEstadisticas.mock.calls[0][0].signal;
  app.rerender(vista({ id: 2 }));
  await waitFor(() => expect(within(region("Préstamos actuales")).getByText("7")).toBeVisible());
  expect(señal.aborted).toBe(true);
  await act(async () => antigua({ activos: 999, vencidos: 999 }));
  expect(screen.queryByText("999")).not.toBeInTheDocument();
  const señales = [getResumenEstadisticas.mock.lastCall[0].signal, getLibrosMasPrestados.mock.lastCall[0].signal];
  app.unmount(); expect(señales.every(s => s.aborted)).toBe(true);
});

import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import App from "../../src/app/App.jsx";
import { AuthContext } from "../../src/features/usuarios/sesion/AuthContext.js";
import { getSupervisedLoans } from "../../src/features/prestamos/servicios/supervision.js";

vi.mock("../../src/features/prestamos/servicios/supervision.js", () => ({ getSupervisedLoans: vi.fn() }));

const activo = {
  id: 1, usuarioId: 2, estudianteNombre: "Ana García", estudianteEmail: "ana@example.com",
  libroId: 3, titulo: "Libro activo", ejemplarId: 4, ejemplarCodigo: "EJ-004",
  fechaPrestamo: "2026-11-01T10:00:00", fechaVencimiento: "2026-12-01T10:00:00",
  fechaDevolucion: null, estado: "ACTIVO",
};
const vencido = { ...activo, id: 5, titulo: "Libro vencido", estado: "VENCIDO" };
const devuelto = { ...activo, id: 6, titulo: "Libro devuelto", estado: "DEVUELTO", fechaDevolucion: "2026-11-20T10:00:00" };
const pagina = (content = [], extra = {}) => ({
  content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0, ...extra,
});

function abrir({ roles = ["LIBRARIAN"], status = "ready", user, expireSession = vi.fn() } = {}) {
  const cuenta = user === undefined ? { id: 10, nombre: "Personal", roles } : user;
  return render(
    <AuthContext.Provider value={{ user: cuenta, status, busy: false, logout: vi.fn(), expireSession }}>
      <MemoryRouter initialEntries={["/admin/prestamos"]}><App /></MemoryRouter>
    </AuthContext.Provider>,
  );
}

beforeEach(() => vi.resetAllMocks());

it.each(["LIBRARIAN", "ADMIN"])("permite entrar a %s y muestra el enlace en la navegación", async (rol) => {
  getSupervisedLoans.mockResolvedValue(pagina());
  abrir({ roles: [rol] });
  expect(screen.getByRole("heading", { name: "Supervisión de préstamos" })).toBeVisible();
  expect(within(screen.getByRole("navigation", { name: "Navegación principal" }))
    .getByRole("link", { name: "Supervisión de préstamos" })).toHaveAttribute("href", "/admin/prestamos");
  expect(await screen.findByText("No hay préstamos registrados en la biblioteca.")).toBeVisible();
});

it("un estudiante no ve el enlace ni puede cargar la página por su URL", () => {
  abrir({ roles: ["STUDENT"] });
  expect(screen.getByRole("alert")).toHaveTextContent("Solo bibliotecarios y administradores pueden supervisar los préstamos.");
  expect(screen.queryByRole("link", { name: "Supervisión de préstamos" })).not.toBeInTheDocument();
  expect(getSupervisedLoans).not.toHaveBeenCalled();
});

it("espera a comprobar la sesión sin consultar préstamos", () => {
  abrir({ status: "checking", user: null });
  expect(screen.getByText("Comprobando sesión…")).toBeVisible();
  expect(getSupervisedLoans).not.toHaveBeenCalled();
});

it("sin sesión redirige al formulario de acceso y no consulta préstamos", () => {
  abrir({ user: null });
  expect(screen.getByLabelText(/^Correo/)).toBeVisible();
  expect(screen.queryByRole("heading", { name: "Supervisión de préstamos" })).not.toBeInTheDocument();
  expect(getSupervisedLoans).not.toHaveBeenCalled();
});

it("muestra carga y no presenta una consulta pendiente como vacía", async () => {
  let resolver;
  getSupervisedLoans.mockReturnValue(new Promise((resolve) => { resolver = resolve; }));
  abrir();
  expect(screen.getByText("Cargando préstamos…")).toBeVisible();
  expect(screen.getByRole("button", { name: "Actualizar" })).toBeDisabled();
  expect(screen.queryByText("No hay préstamos registrados en la biblioteca.")).not.toBeInTheDocument();
  await act(async () => resolver(pagina()));
  expect(screen.getByText("No hay préstamos registrados en la biblioteca.")).toBeVisible();
});

it("muestra estudiante, libro, ejemplar y fechas, y distingue vencidos de devueltos", async () => {
  getSupervisedLoans.mockResolvedValue(pagina([activo, vencido, devuelto]));
  abrir();
  const fila = await screen.findByRole("article", { name: "Libro vencido" });
  expect(within(fila).getByText("Ana García")).toBeVisible();
  expect(within(fila).getByText("ana@example.com")).toBeVisible();
  expect(within(fila).getByText("EJ-004")).toBeVisible();
  expect(within(fila).getByText("01/11/2026")).toBeVisible();
  expect(within(fila).getByText("01/12/2026")).toBeVisible();
  expect(within(fila).getByText("Vencido")).toHaveClass("text-destructive-text");
  const historial = screen.getByRole("article", { name: "Libro devuelto" });
  expect(within(historial).getByText("Devuelto")).toBeVisible();
  expect(within(historial).getByText("20/11/2026")).toBeVisible();
  expect(within(historial).queryByText("Vencido")).not.toBeInTheDocument();
});

it("consulta el estado seleccionado y muestra el historial ordenado por devolución", async () => {
  getSupervisedLoans.mockImplementation(async ({ estado }) => pagina(
    estado === "VENCIDO" ? [vencido] : estado === "DEVUELTO" ? [devuelto] : [activo],
  ));
  const user = userEvent.setup();
  abrir();
  await screen.findByRole("article", { name: "Libro activo" });
  await user.selectOptions(screen.getByLabelText("Estado del préstamo"), "VENCIDO");
  expect(await screen.findByRole("article", { name: "Libro vencido" })).toBeVisible();
  expect(screen.queryByRole("article", { name: "Libro activo" })).not.toBeInTheDocument();
  expect(getSupervisedLoans).toHaveBeenLastCalledWith(expect.objectContaining({ estado: "VENCIDO", page: 0 }));
  await user.selectOptions(screen.getByLabelText("Estado del préstamo"), "DEVUELTO");
  expect(await screen.findByRole("article", { name: "Libro devuelto" })).toBeVisible();
  expect(screen.getByRole("heading", { name: "Historial de devoluciones" })).toBeVisible();
  expect(getSupervisedLoans).toHaveBeenLastCalledWith(expect.objectContaining({ estado: "DEVUELTO", sort: "fechaDevolucion,desc" }));
});

it.each([
  ["ACTIVO", "No hay préstamos activos sin vencer."],
  ["VENCIDO", "No hay préstamos vencidos."],
  ["DEVUELTO", "Todavía no hay devoluciones registradas."],
])("explica la lista vacía para %s", async (estado, mensaje) => {
  getSupervisedLoans.mockResolvedValue(pagina());
  const user = userEvent.setup(); abrir();
  await screen.findByText("No hay préstamos registrados en la biblioteca.");
  await user.selectOptions(screen.getByLabelText("Estado del préstamo"), estado);
  expect(await screen.findByText(mensaje)).toBeVisible();
});

it("pagina y vuelve al principio al cambiar de filtro u ordenación", async () => {
  getSupervisedLoans.mockImplementation(async ({ page }) => pagina([{ ...activo, id: page + 1 }], { page, totalElements: 21, totalPages: 2 }));
  const user = userEvent.setup(); abrir();
  await screen.findByText("Página 1 de 2");
  expect(screen.getByRole("button", { name: "Anterior" })).toBeDisabled();
  await user.click(screen.getByRole("button", { name: "Siguiente" }));
  expect(await screen.findByText("Página 2 de 2")).toBeVisible();
  expect(screen.getByRole("button", { name: "Siguiente" })).toBeDisabled();
  await user.selectOptions(screen.getByLabelText("Estado del préstamo"), "ACTIVO");
  expect(await screen.findByText("Página 1 de 2")).toBeVisible();
  await user.click(screen.getByRole("button", { name: "Siguiente" }));
  await screen.findByText("Página 2 de 2");
  await user.selectOptions(screen.getByLabelText("Orden por fecha de préstamo"), "asc");
  expect(await screen.findByText("Página 1 de 2")).toBeVisible();
  expect(getSupervisedLoans).toHaveBeenLastCalledWith(expect.objectContaining({ estado: "ACTIVO", page: 0, sort: "fechaPrestamo,asc" }));
});

it("reintenta un error sin ocultarlo como una lista vacía", async () => {
  getSupervisedLoans.mockRejectedValueOnce(new Error("Servicio no disponible"))
    .mockResolvedValueOnce(pagina([activo]));
  const user = userEvent.setup(); abrir();
  expect(await screen.findByRole("alert")).toHaveTextContent("Servicio no disponible");
  expect(screen.queryByText("No hay préstamos registrados en la biblioteca.")).not.toBeInTheDocument();
  await user.click(screen.getByRole("button", { name: "Reintentar" }));
  expect(await screen.findByRole("article", { name: "Libro activo" })).toBeVisible();
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
});

it("cancela consultas anteriores y descarta sus respuestas aunque lleguen después", async () => {
  let resolverAntigua;
  getSupervisedLoans.mockResolvedValueOnce(pagina([activo]))
    .mockReturnValueOnce(new Promise((resolve) => { resolverAntigua = resolve; }))
    .mockResolvedValueOnce(pagina([devuelto]));
  const user = userEvent.setup(); abrir();
  await screen.findByRole("article", { name: "Libro activo" });
  await user.selectOptions(screen.getByLabelText("Estado del préstamo"), "VENCIDO");
  const señalAntigua = getSupervisedLoans.mock.calls[1][0].signal;
  expect(screen.queryByRole("article", { name: "Libro activo" })).not.toBeInTheDocument();
  await user.selectOptions(screen.getByLabelText("Estado del préstamo"), "DEVUELTO");
  await screen.findByRole("article", { name: "Libro devuelto" });
  expect(señalAntigua.aborted).toBe(true);
  await act(async () => resolverAntigua(pagina([vencido])));
  expect(screen.queryByRole("article", { name: "Libro vencido" })).not.toBeInTheDocument();
  expect(screen.getByRole("article", { name: "Libro devuelto" })).toBeVisible();
});

it("al actualizar conserva los filtros y corrige una página que ha desaparecido", async () => {
  getSupervisedLoans.mockResolvedValueOnce(pagina([activo], { totalElements: 21, totalPages: 2 }))
    .mockResolvedValueOnce(pagina([activo], { page: 1, totalElements: 21, totalPages: 2 }))
    .mockResolvedValueOnce(pagina([], { page: 1 }))
    .mockResolvedValueOnce(pagina());
  const user = userEvent.setup(); abrir();
  await screen.findByText("Página 1 de 2");
  await user.click(screen.getByRole("button", { name: "Siguiente" }));
  await screen.findByText("Página 2 de 2");
  await user.click(screen.getByRole("button", { name: "Actualizar" }));
  expect(await screen.findByText("No hay préstamos registrados en la biblioteca.")).toBeVisible();
  await waitFor(() => expect(getSupervisedLoans).toHaveBeenLastCalledWith(expect.objectContaining({ estado: "TODOS", page: 0 })));
});

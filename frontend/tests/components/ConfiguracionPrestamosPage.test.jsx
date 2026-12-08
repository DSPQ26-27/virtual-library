import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import App from "../../src/app/App.jsx";
import { AuthContext } from "../../src/features/usuarios/sesion/AuthContext.js";
import { ApiError } from "../../src/shared/servicios/http.js";
import { getConfiguracion, guardarConfiguracion } from "../../src/features/prestamos/servicios/configuracionPrestamos.js";

vi.mock("../../src/features/prestamos/servicios/configuracionPrestamos.js", async (original) => ({
  ...await original(), getConfiguracion: vi.fn(), guardarConfiguracion: vi.fn(),
}));
const admin = { id: 1, nombre: "Ana Admin", email: "ana@example.com", roles: ["ADMIN"] };
const inicial = { diasPrestamo: 30, maxPrestamosActivos: 5, maxRenovaciones: 2,
  actualizadoPorId: null, actualizadoPorNombre: null, actualizadoEn: "2026-12-08T10:00:00" };

function abrir(user = admin) {
  return render(<AuthContext.Provider value={{ user, status: "ready", busy: false, logout: vi.fn() }}>
    <MemoryRouter initialEntries={["/admin/configuracion-prestamos"]}><App /></MemoryRouter>
  </AuthContext.Provider>);
}
async function escribir(usuario, etiqueta, valor) {
  const campo = screen.getByLabelText(etiqueta);
  await usuario.clear(campo);
  if (valor !== "") await usuario.type(campo, valor);
}
beforeEach(() => { vi.resetAllMocks(); getConfiguracion.mockResolvedValue(inicial); });

it("muestra el enlace para ADMIN y la configuración vigente", async () => {
  abrir();
  expect(within(screen.getByRole("navigation", { name: "Navegación principal" }))
    .getByRole("link", { name: "Reglas de préstamo" })).toHaveAttribute("href", "/admin/configuracion-prestamos");
  const vigente = await screen.findByRole("region", { name: "Configuración vigente" });
  expect(within(vigente).getByText("30")).toBeVisible();
  expect(within(vigente).getByText("Valores iniciales de la instalación.")).toBeVisible();
  expect(screen.getByLabelText("Días de préstamo")).toHaveValue(30);
  expect(screen.getByRole("button", { name: "Guardar cambios" })).toBeDisabled();
});

it.each([["STUDENT"], ["LIBRARIAN"]])("impide a %s entrar por URL y oculta el enlace", (rol) => {
  abrir({ ...admin, roles: [rol] });
  expect(screen.getByRole("alert")).toHaveTextContent("Solo administradores pueden configurar las reglas de préstamo.");
  expect(screen.queryByRole("link", { name: "Reglas de préstamo" })).not.toBeInTheDocument();
  expect(getConfiguracion).not.toHaveBeenCalled();
});

it("valida el formulario sin llamar al servidor", async () => {
  const usuario = userEvent.setup();
  abrir();
  await screen.findByLabelText("Días de préstamo");
  await escribir(usuario, "Días de préstamo", "0");
  await escribir(usuario, "Préstamos activos a la vez", "");
  await escribir(usuario, "Renovaciones por préstamo", "11");
  await usuario.click(screen.getByRole("button", { name: "Guardar cambios" }));
  expect(screen.getByText("Debe estar entre 1 y 365.")).toBeVisible();
  expect(screen.getByText("Escribe un número entero.")).toBeVisible();
  expect(screen.getByText("Debe estar entre 0 y 10.")).toBeVisible();
  expect(screen.getByLabelText("Días de préstamo")).toHaveAttribute("aria-invalid", "true");
  expect(screen.queryByRole("group", { name: "Confirmar cambio de reglas" })).not.toBeInTheDocument();
  expect(guardarConfiguracion).not.toHaveBeenCalled();
});

it("pide confirmación, cancelar no guarda y confirmar guarda y muestra el resultado", async () => {
  const usuario = userEvent.setup();
  guardarConfiguracion.mockResolvedValue({ diasPrestamo: 14, maxPrestamosActivos: 3, maxRenovaciones: 1,
    actualizadoPorId: 1, actualizadoPorNombre: "Ana Admin", actualizadoEn: "2026-12-08T11:00:00" });
  abrir();
  await screen.findByLabelText("Días de préstamo");
  await escribir(usuario, "Días de préstamo", "14");
  await escribir(usuario, "Préstamos activos a la vez", "3");
  await escribir(usuario, "Renovaciones por préstamo", "1");

  await usuario.click(screen.getByRole("button", { name: "Guardar cambios" }));
  const confirmacion = screen.getByRole("group", { name: "Confirmar cambio de reglas" });
  expect(confirmacion).toHaveTextContent("préstamos de 14 días, máximo 3 activos a la vez y 1 renovación");
  expect(confirmacion).toHaveTextContent("los préstamos ya hechos conservan sus fechas");
  await usuario.click(within(confirmacion).getByRole("button", { name: "Cancelar" }));
  expect(guardarConfiguracion).not.toHaveBeenCalled();

  await usuario.click(screen.getByRole("button", { name: "Guardar cambios" }));
  await usuario.click(screen.getByRole("button", { name: "Sí, guardar" }));
  expect(guardarConfiguracion).toHaveBeenCalledWith({ diasPrestamo: 14, maxPrestamosActivos: 3, maxRenovaciones: 1 });
  expect(await screen.findByText("Configuración guardada. Se aplica a los préstamos y renovaciones nuevos.")).toBeVisible();
  const vigente = screen.getByRole("region", { name: "Configuración vigente" });
  expect(within(vigente).getByText("14")).toBeVisible();
  expect(within(vigente).getByText("Última modificación: Ana Admin, 8 dic 2026.")).toBeVisible();
});

it("muestra los errores de validación que devuelve el servidor", async () => {
  const usuario = userEvent.setup();
  guardarConfiguracion.mockRejectedValue(new ApiError("Revisa la configuración de préstamos.", {
    status: 400, code: "CONFIGURACION_NO_VALIDA", fieldErrors: { maxPrestamosActivos: "No puede superar los 20 préstamos activos." },
  }));
  abrir();
  await screen.findByLabelText("Días de préstamo");
  await escribir(usuario, "Préstamos activos a la vez", "4");
  await usuario.click(screen.getByRole("button", { name: "Guardar cambios" }));
  await usuario.click(screen.getByRole("button", { name: "Sí, guardar" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("Revisa la configuración de préstamos.");
  expect(screen.getByText("No puede superar los 20 préstamos activos.")).toBeVisible();
  expect(screen.getByLabelText("Préstamos activos a la vez")).toHaveAttribute("aria-invalid", "true");
});

it("si no se puede cargar la configuración muestra el error y permite reintentar", async () => {
  const usuario = userEvent.setup();
  getConfiguracion.mockRejectedValueOnce(new ApiError("El servidor no ha podido completar la operación.", { status: 503 }));
  abrir();
  expect(await screen.findByRole("alert")).toHaveTextContent("El servidor no ha podido completar la operación.");
  await usuario.click(screen.getByRole("button", { name: "Reintentar" }));
  expect(await screen.findByRole("region", { name: "Configuración vigente" })).toBeVisible();
  expect(getConfiguracion).toHaveBeenCalledTimes(2);
});

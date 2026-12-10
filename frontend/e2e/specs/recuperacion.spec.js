import { test, expect } from '@playwright/test';
import { randomUUID } from 'node:crypto';

// API real por la entrada de Vite y el gateway; no se simulan respuestas HTTP.
test('Préstamos se recupera tras reiniciar su proceso y conserva el préstamo', async ({ request }) => {
  test.setTimeout(240_000);
  async function datos(respuesta, estado = 200) {
    expect(respuesta.status(), await respuesta.text()).toBe(estado);
    return respuesta.json();
  }
  async function escribir(ruta, data) {
    const csrf = await datos(await request.get('/api/auth/csrf'));
    return request.post(ruta, { data, headers: { [csrf.headerName]: csrf.token } });
  }
  async function controlar(accion) {
    const respuesta = await request.post(`${process.env.E2E_CONTROL_URL}/servicios/prestamos/${accion}`, {
      headers: { 'X-E2E-Token': process.env.E2E_CONTROL_TOKEN }, timeout: 180_000,
    });
    expect(respuesta.status(), await respuesta.text()).toBe(200);
  }
  const email = `recuperacion-${randomUUID()}@example.com`;
  await datos(await request.post('/api/auth/register', { data: {
    nombre: 'Recuperación E2E', email, password: 'ClaveE2E123!',
  } }), 201);
  await datos(await escribir('/api/auth/login', { email, password: 'ClaveE2E123!' }));
  const catalogo = await datos(await request.get('/api/libros?q=E2E%20Recuperacion'));
  const libro = catalogo.content.find(l => l.titulo === 'E2E Recuperacion');
  expect(libro).toBeTruthy();
  const prestamo = await datos(await escribir('/api/prestamos', { libroId: libro.id }), 201);
  const antes = await datos(await request.get('/api/prestamos/mios'));
  const fechaGuardada = antes.activos.find(p => p.id === prestamo.id).fechaVencimiento;
  try {
    await controlar('detener');
    const caida = await request.get('/api/prestamos/mios');
    expect(caida.status()).toBe(503);
    expect((await caida.json()).codigo).toBe('SERVICIO_NO_DISPONIBLE');
    expect((await request.get('/api/libros?q=E2E%20Recuperacion')).status()).toBe(200);
  } finally {
    await controlar('arrancar');
  }
  const propios = await datos(await request.get('/api/prestamos/mios'));
  expect(propios.activos).toHaveLength(1);
  expect(propios.historial).toHaveLength(0);
  expect(propios.activos.filter(p => p.id === prestamo.id)).toHaveLength(1);
  expect(propios.activos.find(p => p.id === prestamo.id).fechaVencimiento).toBe(fechaGuardada);
  await datos(await escribir(`/api/prestamos/${prestamo.id}/devolucion`));
  const trasDevolver = await datos(await request.get('/api/prestamos/mios'));
  expect(trasDevolver.activos).toHaveLength(0);
  expect(trasDevolver.historial).toHaveLength(1);
  expect(trasDevolver.activos.filter(p => p.id === prestamo.id)).toHaveLength(0);
  expect(trasDevolver.historial.filter(p => p.id === prestamo.id)).toHaveLength(1);
});

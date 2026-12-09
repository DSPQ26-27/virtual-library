import { test, expect } from '@playwright/test';

test('US16: estadísticas responsive, errores parciales y protección con API simulada', async ({ page }, testInfo) => {
  let rol = 'LIBRARIAN', falloRanking = false;
  let resumen = { activos: 12, vencidos: 3 };
  let ranking = { libros: [{ libroId: 7, titulo: 'TítuloExtenso'.repeat(25), totalPrestamos: Number.MAX_SAFE_INTEGER },
    { libroId: 8, titulo: null, totalPrestamos: 1 }], datosIncompletos: true };
  const consultas = { resumen: 0, ranking: 0 };
  await page.route('**/api/**', async (route) => {
    const ruta = new URL(route.request().url()).pathname;
    expect(route.request().method()).toBe('GET');
    if (ruta === '/api/auth/me') return route.fulfill({ json: { id: 1, nombre: 'Personal de estadísticas', email: 'personal@example.com', roles: [rol] } });
    if (ruta === '/api/avisos') return route.fulfill({ json: [] });
    if (ruta === '/api/prestamos/estadisticas/resumen') { consultas.resumen++; return route.fulfill({ json: resumen }); }
    if (ruta === '/api/prestamos/estadisticas/libros-mas-prestados') {
      consultas.ranking++;
      return route.fulfill(falloRanking ? { status: 503, json: { message: 'Servicio no disponible' } } : { json: ranking });
    }
    throw new Error(`Consulta inesperada: ${ruta}`);
  });

  await page.goto('/admin/estadisticas');
  await expect(page.getByRole('heading', { name: 'Estadísticas', exact: true })).toBeVisible();
  const actuales = page.getByRole('region', { name: 'Préstamos actuales' });
  await expect(actuales.getByText('12', { exact: true })).toBeVisible();
  await expect(actuales.getByText('3', { exact: true })).toBeVisible();
  await expect(page.getByText('Título no disponible', { exact: true })).toBeVisible();
  await expect(page.getByText(/Algunos títulos no están disponibles/)).toBeVisible();
  await expect(page.getByRole('list', { name: 'Libros más prestados' }).getByRole('listitem')).toHaveCount(2);

  for (const width of [320, 768, 1280]) {
    await page.setViewportSize({ width, height: 900 }); await page.evaluate(() => document.fonts.ready);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    if (width !== 768) {
      const imagen = testInfo.outputPath(`estadisticas-${width}.png`);
      await page.evaluate(() => window.scrollTo(0, 0)); await page.screenshot({ path: imagen, fullPage: true });
      await testInfo.attach(`estadisticas-${width}`, { path: imagen, contentType: 'image/png' });
    }
  }

  falloRanking = true;
  await page.getByRole('button', { name: 'Actualizar', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveText('Servicio no disponible');
  await expect(actuales.getByText('12', { exact: true })).toBeVisible();
  await expect(page.getByText(/Todavía no hay préstamos registrados/)).toHaveCount(0);
  const llamadasResumen = consultas.resumen;
  falloRanking = false; ranking = { libros: [], datosIncompletos: false };
  await page.getByRole('button', { name: 'Reintentar', exact: true }).click();
  await expect(page.getByText('Todavía no hay préstamos registrados para el ranking.')).toBeVisible();
  expect(consultas.resumen).toBe(llamadasResumen);
  resumen = { activos: 0, vencidos: 0 };
  await page.getByRole('button', { name: 'Actualizar', exact: true }).click();
  await expect(actuales.getByText('0', { exact: true })).toHaveCount(2);

  const antes = { ...consultas }; rol = 'STUDENT';
  await page.reload();
  await expect(page.getByRole('heading', { name: 'No tienes permiso', exact: true })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Estadísticas', exact: true })).toHaveCount(0);
  expect(consultas).toEqual(antes);
});

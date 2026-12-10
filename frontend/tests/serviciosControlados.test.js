import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { crearEnlaceServicio, crearControlServicios } from '../e2e/helpers/servicios-controlados.mjs';

async function entorno(t) {
  const recibidas = [];
  const servidor = createServer((request, response) => {
    recibidas.push({ ruta: request.url, cookie: request.headers.cookie });
    response.setHeader('Content-Type', 'application/json');
    response.end(JSON.stringify({ peticion: recibidas.length }));
  });
  await new Promise(resolve => servidor.listen(0, '127.0.0.1', resolve));
  const enlace = await crearEnlaceServicio(servidor.address().port);
  t.after(async () => {
    await enlace.cerrar();
    servidor.closeAllConnections();
    await new Promise(resolve => servidor.close(resolve));
  });
  return { enlace, recibidas };
}

test('el enlace TCP transmite peticiones y respuestas del servidor sin cambiarlas', async t => {
  const { enlace, recibidas } = await entorno(t);
  const respuesta = await fetch(`${enlace.url}/api/prestamos?estado=VENCIDO`, { headers: { Cookie: 'sesion=prueba' } });
  assert.deepEqual(await respuesta.json(), { peticion: 1 });
  assert.deepEqual(recibidas, [{ ruta: '/api/prestamos?estado=VENCIDO', cookie: 'sesion=prueba' }]);
});

test('cortar y recuperar el enlace provoca un fallo de red y permite recuperar el servicio', async t => {
  const { enlace } = await entorno(t);
  await enlace.pausar();
  await enlace.pausar();
  await assert.rejects(fetch(enlace.url, { signal: AbortSignal.timeout(1000) }));
  await enlace.reanudar();
  await enlace.reanudar();
  assert.deepEqual(await (await fetch(enlace.url)).json(), { peticion: 1 });
});

test('el control E2E exige su token y solo admite los servicios y acciones previstos', async t => {
  const { enlace } = await entorno(t);
  const control = await crearControlServicios({ usuarios: enlace, prestamos: enlace });
  t.after(() => control.cerrar());
  const ejecutar = (ruta, token = control.token) => fetch(`${control.url}${ruta}`, {
    method: 'POST', headers: { 'X-E2E-Token': token },
  });
  assert.equal((await ejecutar('/servicios/usuarios/pausar', 'incorrecto')).status, 401);
  assert.equal((await ejecutar('/servicios/otro/pausar')).status, 404);
  assert.equal((await ejecutar('/servicios/catalogo/pausar')).status, 404);
  assert.equal((await ejecutar('/servicios/usuarios/borrar')).status, 404);
  assert.equal((await ejecutar('/servicios/usuarios/pausar')).status, 200);
  await assert.rejects(fetch(enlace.url, { signal: AbortSignal.timeout(1000) }));
  assert.equal((await ejecutar('/servicios/usuarios/reanudar')).status, 200);
  assert.equal((await fetch(enlace.url)).status, 200);
  assert.equal((await ejecutar('/servicios/prestamos/pausar')).status, 200);
  await assert.rejects(fetch(enlace.url, { signal: AbortSignal.timeout(1000) }));
  assert.equal((await ejecutar('/servicios/prestamos/reanudar')).status, 200);
  assert.equal((await fetch(enlace.url)).status, 200);
});

test('detener y arrancar solo se permiten en procesos registrados y con token válido', async t => {
  const acciones = [];
  const control = await crearControlServicios({ prestamos: {
    detener: async () => acciones.push('detenido'), arrancar: async () => acciones.push('arrancado'),
  } });
  t.after(() => control.cerrar());
  const ejecutar = (servicio, accion, token = control.token) => fetch(`${control.url}/servicios/${servicio}/${accion}`, {
    method: 'POST', headers: { 'X-E2E-Token': token },
  });
  assert.equal((await ejecutar('prestamos', 'detener', 'incorrecto')).status, 401);
  assert.equal((await ejecutar('catalogo', 'detener')).status, 404);
  assert.equal((await ejecutar('prestamos', 'pausar')).status, 404);
  assert.deepEqual(acciones, []);
  assert.equal((await ejecutar('prestamos', 'detener')).status, 200);
  assert.equal((await ejecutar('prestamos', 'arrancar')).status, 200);
  assert.deepEqual(acciones, ['detenido', 'arrancado']);
});

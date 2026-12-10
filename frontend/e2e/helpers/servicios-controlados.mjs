import { createServer as createTcpServer, connect } from 'node:net';
import { createServer as createHttpServer } from 'node:http';
import { randomBytes } from 'node:crypto';

/** Enlace TCP de pruebas: reenvía los bytes reales y permite cortar la comunicación con un servicio. */
export async function crearEnlaceServicio(destino) {
  const sockets = new Set();
  let disponible = true;
  const servidor = createTcpServer(entrada => {
    if (!disponible) { entrada.destroy(); return; }
    const salida = connect({ host: '127.0.0.1', port: destino });
    for (const socket of [entrada, salida]) {
      sockets.add(socket);
      socket.on('close', () => sockets.delete(socket));
    }
    entrada.on('error', () => salida.destroy());
    salida.on('error', () => entrada.destroy());
    entrada.on('close', () => salida.destroy());
    salida.on('close', () => entrada.destroy());
    entrada.pipe(salida).pipe(entrada);
  });
  async function escuchar(puerto) {
    await new Promise((resolve, reject) => {
      const error = cause => { servidor.off('listening', listo); reject(cause); };
      const listo = () => { servidor.off('error', error); resolve(); };
      servidor.once('error', error).once('listening', listo).listen(puerto, '127.0.0.1');
    });
  }
  await escuchar(0);
  const puerto = servidor.address().port;
  return {
    url: `http://127.0.0.1:${puerto}`,
    async pausar() {
      disponible = false;
      for (const socket of sockets) socket.destroy();
      if (servidor.listening) await new Promise(resolve => servidor.close(resolve));
    },
    async reanudar() {
      if (servidor.listening) return;
      await escuchar(puerto);
      disponible = true;
    },
    async cerrar() {
      disponible = false;
      for (const socket of sockets) socket.destroy();
      if (servidor.listening) await new Promise(resolve => servidor.close(resolve));
    },
  };
}

/** Control local del ejecutor E2E; solo actúa sobre sus enlaces y procesos registrados y exige un token aleatorio por ejecución. */
export async function crearControlServicios(enlaces) {
  const token = randomBytes(32).toString('hex');
  let pendiente = Promise.resolve();
  const servidor = createHttpServer(async (request, response) => {
    request.resume();
    response.setHeader('Content-Type', 'application/json');
    if (request.headers['x-e2e-token'] !== token) {
      response.writeHead(401).end(JSON.stringify({ error: 'Control E2E no autorizado' }));
      return;
    }
    const ruta = /^\/servicios\/(usuarios|catalogo|prestamos)\/(pausar|reanudar|detener|arrancar)$/.exec(request.url);
    if (request.method !== 'POST' || !ruta || !Object.hasOwn(enlaces, ruta[1]) || typeof enlaces[ruta[1]][ruta[2]] !== 'function') {
      response.writeHead(404).end(JSON.stringify({ error: 'Control E2E desconocido' }));
      return;
    }
    const [, servicio, accion] = ruta;
    try {
      pendiente = pendiente.catch(() => {}).then(() => enlaces[servicio][accion]());
      await pendiente;
      response.end(JSON.stringify({ servicio, disponible: accion === 'reanudar' || accion === 'arrancar' }));
    } catch {
      response.writeHead(500).end(JSON.stringify({ error: 'No se pudo cambiar el servicio de pruebas' }));
    }
  });
  await new Promise((resolve, reject) => servidor.once('error', reject).listen(0, '127.0.0.1', resolve));
  return {
    url: `http://127.0.0.1:${servidor.address().port}`,
    token,
    async cerrar() {
      servidor.closeAllConnections();
      await new Promise(resolve => servidor.close(resolve));
    },
  };
}

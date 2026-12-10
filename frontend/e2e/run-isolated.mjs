import { randomBytes, randomUUID, randomInt } from 'node:crypto';
import { execFileSync, spawn } from 'node:child_process';
import { createServer } from 'node:net';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { stripVTControlCharacters } from 'node:util';
import path from 'node:path';
import { crearControlServicios, crearEnlaceServicio } from './helpers/servicios-controlados.mjs';

const frontend = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const backend = path.resolve(frontend, '../backend');
const initPostgres = path.resolve(frontend, '../docker/postgres/init');
// Base única "biblioteca" con un esquema y un rol por servicio, como compose.microservicios.yml.
const DB = 'biblioteca';
const ROLES = { usuarios: ['usuarios_user', 'e2e_usuarios'], prestamos: ['prestamos_user', 'e2e_prestamos'],
  catalogo: ['catalogo_user', 'e2e_catalogo'], importacion: ['importacion_user', 'e2e_importacion'] };
const name = `biblioteca-e2e-${randomUUID().slice(0, 12)}`;
const children = [];
const enlaces = [];
let containerId;
let control;
function docker(args) { return execFileSync('docker', args, { encoding: 'utf8', timeout: 120_000 }).trim(); }
const puertosElegidos = new Set();
async function port() {
  // Fuera del rango efímero: las conexiones salientes no ocupan el puerto antes de arrancar Java.
  for (let intento = 0; intento < 50; intento++) {
    const value = randomInt(20000, 30000);
    if (puertosElegidos.has(value)) continue;
    const server = createServer();
    try {
      await new Promise((resolve, reject) => server.once('error', reject).listen(value, '127.0.0.1', resolve));
      await new Promise(resolve => server.close(resolve));
      puertosElegidos.add(value);
      return value;
    } catch (error) {
      if (error.code !== 'EADDRINUSE') throw error;
    }
  }
  throw new Error('No se encontró un puerto libre para el entorno E2E');
}
function start(command, args, options) {
  const child = spawn(command, args, { ...options, stdio: ['ignore', 'pipe', 'pipe'], shell: process.platform === 'win32' && command.endsWith('.cmd') });
  child.reiniciar = () => start(command, args, options);
  child.startupOutput = '';
  child.on('error', error => { child.startupError = error; });
  for (const stream of [child.stdout, child.stderr]) stream.on('data', chunk => {
    child.startupOutput = (child.startupOutput + chunk.toString()).slice(-200_000);
    (stream === child.stdout ? process.stdout : process.stderr).write(chunk);
  });
  children.push(child);
  return child;
}
async function ready(url, child, started) {
  const end = Date.now() + 150_000;
  let lastCheck = 'aún no se ha reconocido el mensaje de arranque';
  while (Date.now() < end) {
    if (child.startupError) throw child.startupError;
    if (child.exitCode !== null || child.signalCode !== null) {
      throw new Error(`El proceso terminó antes de arrancar: ${url} (código: ${child.exitCode}, señal: ${child.signalCode}; última comprobación: ${lastCheck})`);
    }
    if (started.test(stripVTControlCharacters(child.startupOutput))) {
      try {
        const response = await fetch(url, { signal: AbortSignal.timeout(2_000) });
        lastCheck = `HTTP ${response.status}`;
        if (response.ok) {
          console.log(`Servidor disponible: ${url} (${lastCheck})`);
          return;
        }
      } catch (error) {
        lastCheck = `error de conexión: ${error.cause?.message || error.message}`;
      }
    }
    await delay(500);
  }
  throw new Error(`No arrancó ${url}; última comprobación: ${lastCheck}`);
}
function stop(child) {
  if (!child.pid || child.exitCode !== null) return;
  if (process.platform === 'win32') {
    try { execFileSync('taskkill', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' }); } catch { /* ya terminó */ }
  } else child.kill('SIGTERM');
}

try {
  docker(['info', '--format', '{{.ServerVersion}}']);
  containerId = docker(['run', '-d', '--rm', '--name', name, '--label', `biblioteca.e2e=${name}`,
    '-e', `POSTGRES_DB=${DB}`, '-e', 'POSTGRES_USER=e2e_admin', '-e', 'POSTGRES_PASSWORD=e2e_password',
    '-e', `USUARIOS_DB_PASSWORD=${ROLES.usuarios[1]}`, '-e', `PRESTAMOS_DB_PASSWORD=${ROLES.prestamos[1]}`,
    '-e', `CATALOGO_DB_PASSWORD=${ROLES.catalogo[1]}`, '-e', `IMPORTACION_DB_PASSWORD=${ROLES.importacion[1]}`,
    '-v', `${initPostgres}:/docker-entrypoint-initdb.d:ro`, '-p', '127.0.0.1::5432', 'postgres:17.11']);
  const mapping = docker(['port', containerId, '5432/tcp']);
  const dbPort = Number(mapping.match(/:(\d+)$/)?.[1]);
  if (!dbPort) throw new Error(`Puerto PostgreSQL inesperado: ${mapping}`);
  // Se espera a poder entrar por TCP con un rol de servicio: así el script de inicialización
  // (esquemas y roles) ya ha terminado y el servidor definitivo está escuchando.
  let dbReady = false;
  for (let i = 0; i < 120 && !dbReady; i++) {
    try {
      docker(['exec', '-e', `PGPASSWORD=${ROLES.prestamos[1]}`, containerId, 'psql', '-X', '-h', '127.0.0.1',
        '-U', ROLES.prestamos[0], '-d', DB, '-tAc', 'SELECT 1']);
      dbReady = true;
    } catch { await delay(500); }
  }
  if (!dbReady) throw new Error('PostgreSQL E2E no está listo');
  const usuariosPort = await port(); const prestamosPort = await port();
  const catalogoPort = await port(); const importacionPort = await port();
  const backendPort = await port(); const frontendPort = await port();
  // Fallos E2E sin respuestas simuladas: se cortan enlaces TCP de este entorno, no procesos ajenos.
  const usuariosEnlace = await crearEnlaceServicio(usuariosPort);
  const catalogoEnlace = await crearEnlaceServicio(catalogoPort);
  const prestamosEnlace = await crearEnlaceServicio(prestamosPort);
  enlaces.push(usuariosEnlace, catalogoEnlace, prestamosEnlace);
  control = await crearControlServicios({ usuarios: usuariosEnlace, catalogo: catalogoEnlace, prestamos: prestamosEnlace });
  const jdbc = `jdbc:postgresql://127.0.0.1:${dbPort}/${DB}`;
  const common = { ...process.env, SPRING_DATASOURCE_DRIVER_CLASS_NAME: 'org.postgresql.Driver',
    JWT_SECRET: randomBytes(32).toString('hex'),
    INTERNAL_TOKEN: randomBytes(24).toString('hex'),
    E2E_BACKEND_PORT: String(backendPort), E2E_BASE_URL: `http://127.0.0.1:${frontendPort}`,
    E2E_CONTAINER_ID: containerId, E2E_CONTAINER_LABEL: name, E2E_DB_NAME: DB,
    E2E_DB_USUARIOS_ROL: ROLES.usuarios[0],
    E2E_CONTROL_URL: control.url, E2E_CONTROL_TOKEN: control.token };
  for (const key of Object.keys(common)) if (/^SPRING_(FLYWAY_(URL|USER|PASSWORD)|PROFILES_ACTIVE)$/i.test(key)) delete common[key];
  delete common.JAVA_TOOL_OPTIONS; delete common.JDK_JAVA_OPTIONS; delete common.SPRING_APPLICATION_JSON;
  const mvn = process.platform === 'win32' ? 'mvn.cmd' : 'mvn';
  const repo = `-Dmaven.repo.local=${path.join(process.env.USERPROFILE || process.env.HOME, '.m2', 'repository')}`;
  // Se arrancan de uno en uno: "-am" recompila comun-seguridad y dos builds a la vez chocarían.
  const usuarios = start(mvn, [repo, '-pl', 'usuarios-service', '-am', 'spring-boot:run', '-q'], { cwd: backend, env: {
    ...common, SERVER_PORT: String(usuariosPort), SPRING_DATASOURCE_URL: jdbc,
    SPRING_DATASOURCE_USERNAME: ROLES.usuarios[0], SPRING_DATASOURCE_PASSWORD: ROLES.usuarios[1] } });
  await ready(`http://127.0.0.1:${usuariosPort}/actuator/health`, usuarios, /Started UsuariosApplication/);
  // Perfil dev de Préstamos: circulación de las copias 1-4 del perfil dev de Catálogo.
  let prestamos = start(mvn, [repo, '-pl', 'prestamos-service', '-am', 'spring-boot:run', '-q'], { cwd: backend, env: {
    ...common, SERVER_PORT: String(prestamosPort), SPRING_PROFILES_ACTIVE: 'dev',
    SPRING_DATASOURCE_URL: `${jdbc}?currentSchema=prestamos`,
    SPRING_DATASOURCE_USERNAME: ROLES.prestamos[0], SPRING_DATASOURCE_PASSWORD: ROLES.prestamos[1],
    PRESTAMOS_DB_PASSWORD: ROLES.prestamos[1], SPRING_JPA_SHOW_SQL: 'false', AVISOS_INTERVALO: '1s',
    SERVICIOS_USUARIOS_URL: usuariosEnlace.url, SERVICIOS_CATALOGO_URL: catalogoEnlace.url } });
  await ready(`http://127.0.0.1:${prestamosPort}/actuator/health`, prestamos, /Started PrestamosApplication/);
  // Solo controla el proceso hijo de este entorno; mantiene el puerto, configuración y base.
  prestamosEnlace.detener = async () => {
    stop(prestamos);
    for (let i = 0; i < 100; i++) {
      if (prestamos.exitCode !== null || prestamos.signalCode !== null) return;
      await delay(100);
    }
    throw new Error('No terminó el proceso de Préstamos E2E');
  };
  prestamosEnlace.arrancar = async () => {
    if (prestamos.exitCode === null && prestamos.signalCode === null) return;
    prestamos = prestamos.reiniciar();
    await ready(`http://127.0.0.1:${prestamosPort}/actuator/health`, prestamos, /Started PrestamosApplication/);
  };
  // Perfil dev de Catálogo: los libros 1-4 y las copias 1-4 que corresponden a la circulación de Préstamos.
  const catalogo = start(mvn, [repo, '-pl', 'catalogo-service', '-am', 'spring-boot:run', '-q'], { cwd: backend, env: {
    ...common, SERVER_PORT: String(catalogoPort), SPRING_PROFILES_ACTIVE: 'dev',
    SPRING_DATASOURCE_URL: `${jdbc}?currentSchema=catalogo,public`,
    SPRING_DATASOURCE_USERNAME: ROLES.catalogo[0], SPRING_DATASOURCE_PASSWORD: ROLES.catalogo[1],
    CATALOGO_DB_PASSWORD: ROLES.catalogo[1], SPRING_JPA_SHOW_SQL: 'false',
    SERVICIOS_PRESTAMOS_URL: `http://127.0.0.1:${prestamosPort}` } });
  await ready(`http://127.0.0.1:${catalogoPort}/actuator/health`, catalogo, /Started CatalogoApplication/);
  const importacion = start(mvn, [repo, '-pl', 'importacion-service', '-am', 'spring-boot:run', '-q'], { cwd: backend, env: {
    ...common, SERVER_PORT: String(importacionPort), SPRING_DATASOURCE_URL: `${jdbc}?currentSchema=importacion`,
    SPRING_DATASOURCE_USERNAME: ROLES.importacion[0], SPRING_DATASOURCE_PASSWORD: ROLES.importacion[1],
    IMPORTACION_DB_PASSWORD: ROLES.importacion[1],
    SERVICIOS_CATALOGO_URL: catalogoEnlace.url } });
  await ready(`http://127.0.0.1:${importacionPort}/actuator/health`, importacion, /Started ImportacionApplication/);
  const gateway = start(mvn, [repo, '-pl', 'gateway', '-am', 'spring-boot:run', '-q'], { cwd: backend, env: {
    ...common, SERVER_PORT: String(backendPort),
    SERVICIOS_USUARIOS_URL: usuariosEnlace.url, SERVICIOS_PRESTAMOS_URL: prestamosEnlace.url,
    SERVICIOS_CATALOGO_URL: catalogoEnlace.url, SERVICIOS_IMPORTACION_URL: `http://127.0.0.1:${importacionPort}` } });
  await ready(`http://127.0.0.1:${backendPort}/api/health`, gateway, /Started GatewayApplication/);
  const env = common;
  // Libros y copias en el esquema de Catálogo; la circulación de Préstamos se completa con la
  // sincronización interna de Catálogo (la misma que usa la importación).
  execFileSync('docker', ['exec', '-i', containerId, 'psql', '-X', '-v', 'ON_ERROR_STOP=1', '-U', ROLES.catalogo[0], '-d', DB], {
    input: `INSERT INTO libros (titulo, autor, categoria) SELECT 'E2E Pagina ' || lpad(i::text, 2, '0'), 'Autor E2E', 'Categoria E2E' FROM generate_series(1, 25) i;
INSERT INTO libros (titulo, autor, categoria) VALUES ('E2E Prestamo', 'Autor E2E', 'Categoria E2E'), ('E2E FIFO', 'Autor E2E', 'Categoria E2E'), ('E2E Recuperacion', 'Autor E2E', 'Categoria E2E');
INSERT INTO ejemplares (libro_id, codigo) SELECT id, 'COPIA-' || id FROM libros WHERE titulo IN ('E2E Prestamo', 'E2E FIFO', 'E2E Recuperacion');`, stdio: ['pipe', 'inherit', 'inherit'] });
  const sincronizacion = await fetch(`http://127.0.0.1:${catalogoPort}/internal/importacion/sincronizacion`, {
    method: 'POST', headers: { 'X-Internal-Token': common.INTERNAL_TOKEN }, signal: AbortSignal.timeout(30_000) });
  if (!sincronizacion.ok) throw new Error(`Sincronización de circulación fallida: HTTP ${sincronizacion.status}`);
  console.log('Circulación sincronizada:', await sincronizacion.text());
  const vite = start(process.execPath, ['node_modules/vite/bin/vite.js', '--config', 'e2e/vite.config.js', '--host', '127.0.0.1', '--port', String(frontendPort), '--strictPort'], { cwd: frontend, env });
  await ready(env.E2E_BASE_URL, vite, /VITE v.*ready in/);
  const tests = start(process.execPath, ['node_modules/@playwright/test/cli.js', 'test', ...process.argv.slice(2)], { cwd: frontend, env });
  const result = await new Promise((resolve, reject) => { tests.once('error', reject); tests.once('exit', resolve); });
  if (result !== 0) process.exitCode = result || 1;
} catch (error) {
  console.error(error);
  process.exitCode = 1;
} finally {
  for (const child of children.reverse()) stop(child);
  if (control) await control.cerrar();
  for (const enlace of enlaces) await enlace.cerrar();
  if (containerId) {
    try {
      const label = docker(['inspect', '--format', '{{index .Config.Labels "biblioteca.e2e"}}', containerId]);
      if (label === name) docker(['rm', '-f', containerId]);
      else { console.error('La etiqueta del contenedor no coincide; no se ha eliminado'); process.exitCode = 1; }
    } catch (error) { console.error('No se pudo limpiar el contenedor E2E:', error.message); process.exitCode = 1; }
  }
}

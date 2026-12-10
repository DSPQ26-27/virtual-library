# US17 — Administración de usuarios

API (#151) en `backend/usuarios-service` e interfaz React (#152) en
`frontend/src/features/usuarios`. Reutilizan la entidad `Usuario`, la autenticación
y el cliente HTTP común. La tercera tarea (#153) añade la validación E2E descrita abajo.
No se modifica el monolito ni se requieren migraciones.

## Endpoints

El Gateway ya reenvía `/api/usuarios/**` a Usuarios. Todas las operaciones
requieren una cuenta ADMIN activa; se comprueba también su estado y rol actuales
en la base de datos. No se devuelven contraseñas ni hashes.

| Método y ruta | Datos | Respuesta |
|---|---|---|
| `GET /api/usuarios/admin` | `q` opcional: parte del nombre o correo; `page=0`, `size=20` | Página de cuentas, HTTP 200 |
| `PATCH /api/usuarios/admin/{id}/activo` | `{"activo":false}` o `{"activo":true}` | Cuenta actualizada, HTTP 200 |
| `PATCH /api/usuarios/admin/{id}/rol` | `{"rol":"LIBRARIAN"}` | Cuenta actualizada, HTTP 200 |

La búsqueda ignora mayúsculas y espacios exteriores; `%` y `_` son caracteres
literales. Admite hasta 254 caracteres. La paginación empieza en 0, acepta
tamaños de 1 a 100 y ordena por nombre e id. Una búsqueda sin resultados devuelve
`content: []` y totales a cero.

Ejemplo de listado:

```json
{
  "content": [{"id":7,"nombre":"Ana","email":"ana@example.com","rol":"STUDENT","activo":true}],
  "page":0,"size":20,"totalElements":1,"totalPages":1
}
```

Los PATCH devuelven un objeto con los mismos campos que cada elemento de
`content`. Los roles admitidos son `STUDENT`, `LIBRARIAN` y `ADMIN`; también se
aceptan `ESTUDIANTE`, `BIBLIOTECARIO` y `ADMINISTRADOR`, sin distinguir mayúsculas.
Las asignaciones y respuestas usan el nombre canónico en inglés.

## Seguridad y errores

- Se utiliza la cookie `BIBLIOTECA_TOKEN`. Los PATCH necesitan además la cookie
  CSRF y el token devuelto por `GET /api/auth/csrf` en `X-CSRF-TOKEN`.
- Un administrador no puede desactivar su propia cuenta ni asignarse un rol
  distinto de ADMIN. Mantener su cuenta activa o su rol ADMIN sí está permitido.
- Desactivar solo cambia `activo`: conserva la identidad, las credenciales y las
  referencias de préstamos e historial. El login existente rechaza la cuenta
  desactivada con HTTP 401; reactivarla permite iniciar sesión otra vez.
- Los cambios se aplican en una transacción con bloqueo de las cuentas afectadas
  en orden de id, para evitar actualizaciones perdidas entre administradores.
- Un JWT anterior no permite usar esta API si su administrador ha sido
  desactivado o ha perdido el rol en la base de datos. Los demás servicios siguen
  validando los roles incluidos en sus JWT: para recibir los nuevos permisos se
  necesita iniciar sesión de nuevo; los JWT anteriores conservan sus claims
  hasta caducar. No se incorpora revocación global de sesiones en esta tarea.

| HTTP | Motivo / `codigo` |
|---|---|
| 400 | Datos, rol, id o paginación no válidos: `DATOS_NO_VALIDOS` |
| 401 | Sin autenticación válida |
| 403 | Sin permisos, administrador inactivo o CSRF inválido |
| 404 | Cuenta inexistente: `USUARIO_NO_ENCONTRADO` |
| 409 | Desactivación o retirada del rol propias: `AUTOMODIFICACION_NO_PERMITIDA` |

Los errores siguen el formato `ProblemDetail` de seguridad, con `codigo` y
`message`.

## OpenAPI y pruebas

Con Usuarios arrancado en su puerto predeterminado 8081:

- Swagger UI: `http://localhost:8081/swagger-ui/index.html`.
- OpenAPI: `http://localhost:8081/v3/api-docs`, etiqueta «Administración de usuarios».

El Swagger del Gateway corresponde actualmente a Préstamos; para esta API se
consulta el del servicio de Usuarios.

Desde `backend`:

```powershell
mvn --batch-mode --no-transfer-progress -pl usuarios-service -am verify
```

`AdministracionUsuariosServiceUnitTests` cubre reglas, normalización, límites y
protección propia. `AdministracionUsuariosIntegrationTests` usa Spring, H2 y
cookies JWT/CSRF reales para comprobar persistencia, búsqueda, permisos, login,
errores y el documento OpenAPI. Se complementan con los escenarios E2E de #153.

Verificación realizada: 24 tests nuevos (13 unitarios y 11 de integración y
seguridad); 89 tests correctos en total entre Usuarios y Seguridad común.
`verify` finaliza correctamente con un 97,99 % de cobertura de líneas en Usuarios.

## Interfaz React (#152)

La sección «Administración de usuarios» está en `/admin/usuarios`. Solo ADMIN ve
el enlace y puede entrar; sin sesión se redirige al login. Reutiliza `RutaProtegida`,
los formularios, botones, avisos y el diseño responsive de la aplicación.

- Lista nombre, correo, rol y estado de cada cuenta, con búsqueda y paginación.
- Cambiar un selector no envía datos: se confirma con «Guardar rol».
- Activar y desactivar exigen confirmación; «Cancelar» no envía ninguna petición.
- Los controles de la cuenta propia están bloqueados y muestran el motivo.
- Las escrituras utilizan el JWT y CSRF del cliente común. Tras guardar se vuelve
  a consultar la API; los errores no se presentan como cambios correctos.
- Se muestran carga, errores con reintento, listas vacías y confirmaciones de éxito.
  Las consultas obsoletas se cancelan y las escrituras simultáneas se bloquean.

Desde `frontend`:

```powershell
npm run test:unit
npm run test:components
npm run lint
npm run build
```

Se añaden 9 tests del cliente y los permisos y 16 tests de componentes para la
pantalla. Estas pruebas usan respuestas simuladas; la sección siguiente cubre los
servicios reales.

Verificación de frontend: 170 tests de Node y 42 de componentes correctos, lint y
compilación correctos. Revisión en Chromium con API simulada a 1280, 390 y 320 px,
incluidos nombres largos y confirmaciones, sin desbordamiento horizontal.

## Validación integrada (#153)

`frontend/e2e/specs/administracion-usuarios.spec.js` incorpora nueve escenarios
Chromium con React → Gateway → Usuarios y PostgreSQL real. La conservación del
historial utiliza también Catálogo y Préstamos reales. No se interceptan respuestas HTTP.

| Escenarios | Comprobación |
|---|---|
| Listado | Búsqueda por nombre/correo, paginación, lista vacía y ausencia de credenciales. |
| Estudiante y bibliotecario (2) | Sin enlace, URL rechazada y HTTP 403 al consultar, activar/desactivar o cambiar roles por API con CSRF válido. |
| Activación e historial | Cancelar no cambia la cuenta; desactivar impide el login con HTTP 401; reactivar recupera el acceso con la misma identidad. |
| Roles | Cambios LIBRARIAN → ADMIN → STUDENT desde React; un nuevo login aplica el rol a la navegación y a las APIs de administración y préstamos. |
| JWT anteriores (2) | Perder ADMIN o quedar inactivo impide inmediatamente listar y modificar cuentas, aunque el JWT anterior aún incluya ADMIN. |
| Sesión, CSRF y cuenta propia | HTTP 401 anónimo, HTTP 403 sin CSRF y HTTP 409 al intentar desactivarse o quitarse el rol; controles propios bloqueados. |
| Responsive | Listado y confirmaciones con nombres largos a 320, 768 y 1280 px, sin desbordamiento horizontal. |

El caso de historial registra una cuenta, crea dos libros con sus ejemplares,
pide ambos préstamos y devuelve uno mediante las APIs. Compara los registros de
supervisión antes y durante la desactivación, incluidos estudiante y fechas, y
verifica después de reactivar que el préstamo activo y la devolución siguen iguales.

Se reutiliza `e2e/run-isolated.mjs`: crea un PostgreSQL temporal etiquetado,
esquemas y roles separados, secretos aleatorios y puertos propios; arranca Usuarios,
Préstamos, Catálogo, Importación, Gateway y Vite. El único cambio de rol por SQL en
la preparación de US17 crea el primer ADMIN, tras verificar id, etiqueta y base del
contenedor. Los demás cambios de roles/estado pasan por las APIs o la interfaz.
Al terminar, el ejecutor para sus procesos y elimina su contenedor; no usa los
volúmenes ni los datos locales de Compose.

Requisitos: Docker activo, Java 21 y Maven en PATH, dependencias de frontend y
Chromium instalado (`npx playwright install chromium`). Desde `frontend`:

```powershell
npm run test:e2e -- administracion-usuarios.spec.js
npm run test:e2e
```

El primer comando ejecuta los nueve casos de US17; el segundo incluye también
los doce recorridos anteriores. Ambos crean un entorno aislado nuevo. No ejecutar
el spec directamente contra una base de desarrollo.

Para verificar la regresión del backend, desde `backend`:

```powershell
mvn --batch-mode --no-transfer-progress -pl usuarios-service,prestamos-service,gateway -am verify
```

Los escenarios quedan incluidos en el comando E2E del workflow existente de
GitHub Actions. Informe: `frontend/playwright-report/e2e/index.html`. Capturas y
trazas: `frontend/test-results/e2e/`; las imágenes `usuarios-320.png` y
`usuarios-1280.png` se adjuntan al informe. Los artefactos están excluidos de Git.

Resultados locales del 8 de diciembre de 2026:

| Verificación | Resultado |
|---|---|
| Backend (Usuarios, Préstamos, Gateway y Seguridad común) | 298 tests correctos; controles JaCoCo superados |
| Node | 170 tests correctos |
| Componentes React | 42 tests correctos |
| Lint y compilación | Correctos |
| E2E completa | 21/21: nueve nuevos de US17 y doce anteriores; ninguno omitido |
| Limpieza | Sin contenedores E2E residuales ni servidores de prueba escuchando en sus puertos |

La validación de roles respeta la autenticación JWT existente: los nuevos permisos
generales se obtienen al iniciar sesión de nuevo. El rechazo inmediato de un ADMIN
desactivado o degradado se comprueba en la API de cuentas; no acredita revocación
global de JWT en otros servicios. La revisión e integración del PR en GitHub son
posteriores a esta validación local.

# US17 — Administración de usuarios

API (#151) en `backend/usuarios-service` e interfaz React (#152) en
`frontend/src/features/usuarios`. Reutilizan la entidad `Usuario`, la autenticación
y el cliente HTTP común. La validación E2E de la tercera tarea (#153) queda pendiente.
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

`AdministracionUsuariosServiceTests` cubre reglas, normalización, límites y
protección propia. `AdministracionUsuariosIntegrationTests` usa Spring, H2 y
cookies JWT/CSRF reales para comprobar persistencia, búsqueda, permisos, login,
errores y el documento OpenAPI. La validación completa entre servicios y la prueba
E2E quedan para la tercera tarea de US17.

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
pantalla. Estas pruebas usan respuestas simuladas; la E2E con los servicios reales
corresponde a #153.

Verificación de frontend: 170 tests de Node y 42 de componentes correctos, lint y
compilación correctos. Revisión en Chromium con API simulada a 1280, 390 y 320 px,
incluidos nombres largos y confirmaciones, sin desbordamiento horizontal.

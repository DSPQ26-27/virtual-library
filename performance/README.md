# Rendimiento: carga y estrés (#126)

Gatling 3.16.1 y Java 21. Las pruebas usan la aplicación real: gateway,
Usuarios, Catálogo, Préstamos, Importación y PostgreSQL 17.11, en Docker.
No se levanta React/Nginx: se mide la API y sus comunicaciones internas.

## Ejecutar

Con Docker Desktop abierto, Java 21 y Maven disponibles, desde `performance`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\bateria.ps1 -Prueba Smoke
powershell -NoProfile -ExecutionPolicy Bypass -File .\bateria.ps1 -Prueba Carga
powershell -NoProfile -ExecutionPolicy Bypass -File .\bateria.ps1 -Prueba Estres
```

Ejecutar primero el smoke y revisar su HTML antes de continuar. `-Prueba Todo`
encadena las tres pruebas y se detiene si falla el smoke.

| Prueba | Inyección | Duración por ejecución |
|---|---|---|
| Smoke | Un cliente alternando dos estudiantes | Un recorrido completo, máximo 3 min |
| Carga | 10, 25 y 50 usuarios simultáneos, por separado | 60 s de calentamiento + 300 s medidos |
| Estrés | Un usuario nuevo cada segundo; los anteriores siguen activos | Una ejecución, hasta confirmar degradación o llegar a 30 min |

En estrés se preparan antes de medir 2100 estudiantes y 2300 ejemplares:
2000 cuentas elegibles tienen un libro disponible distinto; 50 estudiantes con
préstamos vencidos y otros 50 con espera se reservan para sus situaciones.
Las cuentas se registran por la API con BCrypt; esta preparación puede tardar.

Durante Gatling entra **un usuario nuevo cada segundo, sin mesetas**. Cada usuario
inicia sesión y repite operaciones con pausas mientras entran más usuarios.
Reautentica a los 25 minutos de sesión, renovando JWT y CSRF antes de su caducidad.
Una entrada por segundo no significa una petición por segundo: los anteriores
siguen enviando peticiones. El entorno y la base se mantienen durante toda la prueba.
`EstresSimulation.java` define esa entrada continua; `ControlEstres.java` revisa los resultados.

El primer minuto es de calentamiento, y también siguen entrando usuarios durante él.
Después se revisan p95 < 500 ms, p99 < 1000 ms y errores < 1 % cada 30 segundos.
Los intervalos de 120 segundos solo agrupan las métricas; no detienen la subida.
Para confirmar degradación se necesitan dos revisiones con muestras nuevas de la
misma operación/métrica en ese intervalo. Mínimos: 50 muestras para p95, 100 para
p99 y errores. Se guardan el primer incumplimiento y la confirmación por separado.
Estas revisiones acumulan los datos del intervalo: no son ventanas independientes.
Los percentiles por intervalo usan rango más cercano; pueden diferir del redondeo de Gatling.

Al confirmar degradación se deja terminar las operaciones y se detiene la prueba.
Encontrarla es un resultado esperado del estrés. Hay un límite de ejecución de 30 min, incluyendo calentamiento, y hasta
2 min para terminar operaciones: pueden entrar hasta 1800 usuarios. La reautenticación
evita interpretar la caducidad de la sesión JWT como un fallo de rendimiento. Si no se
confirma degradación se informa `limite-no-encontrado`, sin inventar una capacidad.
`-Duracion` en estrés significa tiempo total máximo (180–1800 s), no tiempo por nivel.

Un usuario que falla se retira para no repetir escrituras inciertas. El máximo
real observado y los usuarios previstos se muestran por separado. Agotar cuentas,
perder todos los usuarios operativos o recortar operaciones invalida la ejecución.
El supervisor no hace HTTP y no se cuenta como estudiante en las tablas.

Para repetir solo un caso, por ejemplo:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\ejecutar.ps1 -Modo Carga -Usuarios 25 -Duracion 300
```

## Qué ocurre en cada ejecución

1. `ejecutar.ps1` compila el backend y crea un proyecto Docker exclusivo, con
   contraseñas aleatorias, red, volumen y puerto local propios.
2. `verificar-entorno.ps1` comprueba contenedores, configuración y salud.
   `EntornoSeguro.java` repite la verificación antes de enviar tráfico.
3. Se importa `catalogo/catalogo_100k.zip` por la API y se registran 500 estudiantes
   en smoke/carga o 2100 en estrés, con BCrypt. Importación y registros quedan fuera del intervalo medido.
4. `datos-prestamos.sql` prepara 1000 copias en smoke/carga o 2300 en estrés,
   con 700 o 2000 disponibles respectivamente, 200 prestadas y 100 inactivas; 200 préstamos activos (50 vencidos), 100 devueltos y 50 esperas.
   Se comprueba la coherencia y se ejecuta ANALYZE antes de medir.
5. Gatling usa login real, cookie JWT y CSRF. En carga autentica por visita; en
   estrés, al entrar y tras 25 minutos de sesión. Mezcla recorridos de búsqueda/detalle
   (60 %), préstamo (20 %), renovación/devolución (10 %) y espera (10 %), con
   pausas de 2 a 8 segundos. El smoke verifica también asignación tras devolución.
6. Se comprueba la integridad final: duplicados, límites, referencias, estados y
   réplica de Catálogo. Se dejan hasta 30 s para vaciar el outbox fuera de la medida.
7. Se guarda el HTML completo y su resumen; finalmente se elimina solo ese
   entorno temporal. La base habitual de la aplicación permanece separada.

Hay 400 cuentas elegibles en smoke/carga y 2000 en estrés, cada una con un libro
libre distinto. En carga se
prestan y liberan por visita; en estrés se mantienen hasta que termina el usuario. Las cuentas que fallan
quedan en cuarentena. Agotar cuentas o recortar visitas invalida la ejecución:
no demuestra el límite de la aplicación. Devolver/cancelar para restaurar el
estado añade tráfico de mantenimiento, identificado en los informes.

## Objetivos e informes

Para carga, por operación del grupo `Medicion`: p95 < 500 ms, p99 < 1000 ms, errores < 1 % y
alguna petición de cada proceso. El smoke exige sus 24 peticiones correctas.
Las visitas iniciadas durante el calentamiento conservan ese grupo completo;
las medidas tienen hasta 120 s adicionales para terminar. El resumen global
incluye calentamiento, mantenimiento y finalización: revisar el HTML por operación.

Los HTML completos quedan en `docs/performance/smoke/`, `carga-10/`, `carga-25/`,
`carga-50/` y `estres/`. Repetir un caso sustituye su carpeta y conserva las
otras. Abrir `docs/performance/index.html`. El resumen incluye p95, p99, RPS,
errores, integridad, versión del código y cambios pendientes. En estrés,
`docs/performance/estres/etapas.html` muestra los intervalos y la primera degradación.
La operación que tarda más es un síntoma; no demuestra la causa interna del cuello de botella.

Los auxiliares locales usan nombres fijos en `target/`: `catalogo.json`,
`usuarios.csv`, `prestamos.json`, `casos.json`, `estado-ejecucion.json`,
`integridad.json`, `estres.json` y `gatling.log`. No se añaden a Git. La salida cruda de Gatling
se sustituye antes de cada caso; los HTML conservados están fuera de `target`.

Anotar manualmente máquina, versiones y recursos de Docker en
[las condiciones de las evidencias](../docs/performance/LEEME.md).
No hay límites individuales de CPU/RAM, igual que en el Compose de la app.
Los resultados son locales y no equivalen a capacidad de producción.

El workflow manual `Informes de rendimiento - Pages` publica los informes ya
revisados, según [el flujo de GitHub Pages](https://docs.github.com/en/pages/getting-started-with-github-pages/using-custom-workflows-with-github-pages).
No ejecuta Gatling. Requiere configurar Pages como GitHub Actions y guardar los
HTML completos en Git. La publicación no se ha ejecutado desde aquí.

## Comprobar el código sin lanzar carga

```powershell
mvn test
powershell -NoProfile -ExecutionPolicy Bypass -File .\src\test\powershell\Verificaciones.Tests.ps1
```

JUnit comprueba cuentas, persistencia de usuarios, detección de degradación y
clasificación de errores. PowerShell verifica
la conservación de informes y la distinción entre fallos y datos agotados usando
archivos temporales; no levanta la app ni ejecuta Gatling.

Para inspeccionar solamente los datos: `ejecutar.ps1 -PrepararDatos` prepara el
entorno y espera Enter para cerrarlo. Sin argumentos lo prepara vacío.
`-ImportarCatalogo` y `-PrepararUsuarios` permiten inspeccionar fases anteriores.

Smoke, carga y estrés continuo ya están ejecutados y sus HTML están guardados.
Los resultados y la máquina están documentados en `docs/performance/LEEME.md`,
incluida una comprobación de búsqueda Unicode reproducida y corregida en el feeder
de futuras ejecuciones; los informes históricos conservan su resultado original. Para cerrar la entrega
faltan confirmar/subir, revisar/integrar y publicar/enlazar los informes desde Pages.
Resistencia, tamaños de catálogo y fallo de servicio corresponden a #127;
el análisis de límites y mejoras, a #128.

La preparación exporta también `textoBusqueda = lower(titulo)` desde PostgreSQL.
Gatling busca por ese texto para que el recorrido positivo use la misma conversión
a minúsculas que la BD (por ejemplo, con la I turca `İ`). El título original se conserva.
Los datos anteriores sin ese campo deben regenerarse con el lanzador.

La CI ejecuta JUnit y las comprobaciones PowerShell de performance en Windows,
sin lanzar Gatling ni Docker. `src/test/resources/busqueda-unicode.sql` conserva
la reproducción mínima PostgreSQL del caso Unicode, sin modificar tablas.

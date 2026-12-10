# Evidencias de la tarea #126

Los HTML completos se guardan por caso: `smoke/`, `carga-10/`, `carga-25/`,
`carga-50/` y `estres/`. Se actualiza el mismo caso sin borrar los otros.
`index.html` enlaza solo informes generados; `resumen.json` contiene sus metricas.
Smoke, carga de 10/25/50 y estres continuo ya se han ejecutado. Los HTML y los
resumenes de cada caso existen y la integridad final es correcta en todos.

## Resultados locales del 10 de diciembre de 2026

| Caso | Resultado | Peticiones | p95 global ms | p99 global ms | RPS global | Errores |
|---|---|---:|---:|---:|---:|---:|
| smoke | correcta | 24 | 585 | 1669 | 6 | 0 % |
| carga-10 | correcta | 1715 | 69 | 94 | 4.56 | 0 % |
| carga-25 | correcta | 4277 | 65 | 117 | 11.34 | 0 % |
| carga-50 | correcta | 8540 | 65 | 76 | 22.59 | 0 % |
| estres | degradacion-detectada | 144070 | 176 | 885 | 117.8 | 0.0007 % |

Los globales incluyen calentamiento y finalizacion; no sustituyen los resultados
por operacion. El smoke comprueba recorridos correctos, no impone SLO de latencia.

El estres continuo (maximo configurado de 1800 s, una entrada/s y 2000 cuentas
preparadas) se detuvo al confirmar degradacion a los 1200 s, con 1200 usuarios
trabajando. Renovar incumplio p99: 1501 ms frente a un objetivo inferior a 1000 ms,
con 457 muestras en la revision. En el ultimo intervalo tambien se observaron
p99 de 1633 ms en Prestar y aproximadamente 221.33 peticiones/s. El primer aviso
habia sido Prestar, p99 de 1068 ms a los 240 s; no se confirmo como sostenido.

Se registro una unica comprobacion fallida: Buscar respondio HTTP 200 en 8 ms a
los 731 s, pero `totalElements` fue 0 cuando el recorrido esperaba al menos 1.
Se retiro esa cuenta. La revision ha reproducido exactamente un titulo incompatible entre las 2000
cuentas: libro 1029, cuyo titulo empieza por `İran` (I turca con punto, U+0130).
Java `toLowerCase(Locale.ROOT)` genera `i` + U+0307; PostgreSQL 17.11, con la
configuracion del ensayo, genera `i` sin ese punto. La consulta positiva no encuentra
su propia ficha. No es evidencia de saturacion ni de un fallo HTTP.

La preparacion ahora exporta `textoBusqueda = lower(titulo)` y Gatling utiliza esa
consulta, conservando el titulo original. Se ha comprobado el caso Unicode y los
2000 datos de busqueda en PostgreSQL aislado. La normalizacion de la API para
consultas Unicode escritas con mayusculas sigue siendo una mejora propuesta;
no se modifica el backend en #126. Los HTML historicos se conservan intactos:
siguen mostrando su unica comprobacion fallida. No se afirma que la bateria completa
se haya repetido despues de este ajuste; los proximos ensayos regeneran el feeder.
No se agotaron cuentas y todas las vueltas medidas terminaron. No hubo duplicados,
limites de prestamos superados, estados incoherentes ni outbox pendiente al finalizar.

Este ensayo identifica una degradacion de latencia en este escenario local, no
una capacidad maxima de produccion ni una causa interna confirmada del cuello de botella.

## Maquina y herramientas

Datos consultados despues de la ejecucion; no se instalaron limites ni muestreadores:

- Equipo Acer TravelMate P214-55-TCO; Intel Core i3-1315U (13. generacion), 6 nucleos
  y 8 procesadores logicos; 15.70 GiB de RAM fisica visible al sistema.
- Microsoft Windows 11 Pro Education, version 10.0.26300.
- Docker Desktop: cliente y servidor 29.9.2, backend WSL2 con kernel
  6.18.58.1-microsoft-standard-WSL2; 8 CPU logicas y 8165949440 bytes de memoria
  visibles al motor (aproximadamente 7.61 GiB), compartidos entre contenedores.
- Java local: Eclipse Adoptium OpenJDK 21.0.12.1; Apache Maven 3.10.0.
- PostgreSQL 17.11, Gatling 3.16.1 y plugin Maven 4.22.3. Java 21 en contenedores.
- Cada resumen guarda el commit base y los archivos con cambios pendientes durante
  la ejecucion. El codigo estaba sin confirmar; revisar estos datos en el commit final.
- No se midio historicamente el consumo de CPU/RAM ni las conexiones de PostgreSQL
  durante estos ensayos. Tampoco se registro toda la actividad ajena a la prueba;
  en la comprobacion posterior seguia activo el contenedor `biblioteca-postgres`.
  Las mediciones de recursos y las pruebas de #127 se documentaran por separado.

## Configuracion

- PostgreSQL 17.11, Java 21 en contenedores, Gatling 3.16.1 y plugin 4.22.3.
- Entrada por gateway; frontend/Nginx excluidos. Base temporal separada y limpia por caso; en estres se mantiene durante toda la subida.
- Sin limites individuales de CPU/RAM, como el Compose de la app; Docker comparte los recursos del equipo.
- 100000 libros. Smoke/carga: 500 estudiantes y 1000 copias; estres: 2100 estudiantes
  y 2300 copias. Un bibliotecario en ambos casos. Se conservan 200 prestamos activos
  (50 vencidos), 100 devueltos y 50 solicitudes de espera.
- 400 cuentas elegibles en smoke/carga y 2000 en estres, con un libro libre distinto para cada una.
- El registro y la importacion ocurren antes de medir. Login real, cookie y CSRF: por visita en carga y al entrar y tras 25 minutos de sesion en estres.
- Mezcla probabilistica de visitas: 60 % consultas, 20 % prestamo, 10 % renovacion/devolucion,
  10 % espera. Pausas de 2 a 8 segundos. Son hipotesis, no trafico observado.
- Se devuelve la copia o cancela la espera al terminar la visita para poder repetirla.
  Las peticiones de mantenimiento tambien consumen recursos y aparecen en los informes.
- Cuentas con errores quedan en cuarentena para no propagar prestamos de resultado incierto.
  Agotar las cuentas, perder todos los usuarios operativos o recortar visitas invalida la ejecucion; no demuestra un limite del servidor.

## Escenarios

- Smoke: un cliente alterna dos estudiantes, comprueba los cinco procesos y la asignacion
  al devolver; 24 peticiones, cero errores. No es una medicion de capacidad.
- Carga: ejecuciones independientes de 10, 25 y 50 usuarios simultaneos. Un minuto de
  calentamiento y cinco minutos de inicios de visitas medidos por nivel.
- Estres continuo: entra un usuario nuevo cada segundo, sin mesetas, y los anteriores
  repiten operaciones con pausas. Autenticacion al entrar y tras 25 minutos de sesion; las cuentas
  se preparan antes de Gatling. Se mantienen los mismos servicios y la misma base.
  Calentamiento de 60 s con entrada continua. Maximo de 30 minutos incluyendo
  calentamiento (hasta 1800 usuarios); terminar antes si se confirma degradacion.
  Se renuevan login, JWT y CSRF a los 25 minutos de sesion para que su caducidad
  a los 30 minutos no se confunda con degradacion. La reautenticacion consume
  recursos reales y queda incluida en las metricas.
  Los intervalos de 120 s solo agrupan metricas y no cambian el ritmo de entrada.
  Se requieren dos revisiones con muestras nuevas, separadas por al menos 30 s,
  de la misma operacion/metrica para confirmar degradacion. Se acumulan los datos
  del intervalo; las revisiones no son ventanas independientes. Minimo de muestras:
  50 para p95, 100 para p99 y errores. El primer incumplimiento y la confirmacion
  se guardan por separado. Llegar al tiempo maximo sin confirmar degradacion
  significa que el limite no se ha encontrado dentro del rango probado.
  El supervisor no hace HTTP. Los usuarios que fallan se retiran: se informa del
  maximo real observado. Los datos e historial evolucionan durante el estres;
  ese efecto se mide junto al aumento de usuarios, no solo concurrencia.
- Se dejan hasta 120 segundos para terminar las visitas iniciadas antes del cierre.
  El grupo se decide al iniciar cada visita: las que empezaron en calentamiento quedan
  identificadas completas como Calentamiento; las visitas medidas pueden terminar despues
  de la ventana de inyeccion. Los globales incluyen ambas fases y el vaciado final.

SLO propuestos por operacion (grupo `Medicion` en carga y intervalos `Intervalo-...` en estres): p95 < 500 ms, p99 < 1000 ms, errores < 1 %,
y al menos una peticion por proceso. Consultar las tablas por peticion en el HTML;
los globales del resumen no sustituyen esos criterios. Un 409 inesperado cuenta como fallo.
Separar errores de transporte/5xx de respuestas o comprobaciones incorrectas antes de
atribuir un cuello de botella. El informe de limites y propuestas corresponde a #128.

En carga tambien se exige menos del 1 % de visitas medidas fallidas, incluyendo errores de
CSRF, logout y mantenimiento. Al terminar se consultan duplicados, limites,
referencias y coherencia de estados; el outbox dispone de hasta 30 s adicionales
para sincronizar la replica de Catalogo. Esta consulta queda fuera de Gatling.

## Publicacion

Tras ejecutar y revisar los casos, incluir las carpetas HTML completas en el commit
de #126. El workflow manual `Informes de rendimiento - Pages` puede publicar `docs/`;
la pagina queda bajo `/performance/`. Requiere configurar Pages como GitHub Actions
y permisos del repositorio. Preparar este workflow no significa que Pages ya este publicado.
Las pruebas de resistencia, volumen y fallo de servicio corresponden a #127.

El HTML `estres/etapas.html` incluye p95, p99, RPS y errores por intervalo y operacion;
`resumen.json` conserva primer incumplimiento, degradacion confirmada y tipos de error
(HTTP, transporte/timeout o comprobacion del cuerpo). Los percentiles de intervalo usan
rango mas cercano; los globales proceden del informe Gatling completo. Identificar
la primera operacion lenta no demuestra aun el cuello de botella interno: eso se
analiza en #128. El modelo anterior de estres por visitas/s se ha retirado.

## Estado de entrega de #126

Los tres criterios tecnicos estan cubiertos: carga en varios niveles, estres
creciente con degradacion observada y HTML completos guardados. La incidencia de
busqueda esta reproducida, clasificada y corregida en el feeder de futuras ejecuciones. Sigue pendiente confirmar/subir
los cambios, revisar/integrar la entrega y publicar/enlazar estos informes desde
GitHub Pages segun la Definition of Done. El workflow manual esta preparado;
no se ha verificado una publicacion de esta entrega.

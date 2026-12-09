# Estado de la aplicación

Actualizado el **8 de diciembre de 2026**. Este documento resume cómo está todo y qué
falta, para retomar el trabajo sin tener que reconstruirlo.

## Versiones en uso

| Pieza | Versión | Dónde |
|---|---|---|
| App en el teléfono y la web | **2.6.0+38** | APK instalado por cable · gastos.axchisan.com |
| App en el Mac | **2.6.0+38** | `/Applications/Mis gastos.app` |
| Backend | fase 3c (ETag y `/api/inicio`) | Lambda `calculadora-gastos-api`, alias `live` |
| Esquema de base de datos | migración **V20** | Neon, proyecto de la Calculadora (V12: movimientos detectados; V13: saldos que siguen a lo apuntado; V14: reglas con deuda; V15: claves de ingesta; V16: día a día del plan; V17: plan de pagos de deudas; V18: gastos en dólares; V19: cuenta de cada movimiento y traslados; V20: cuenta de cuotas y abonos) |
| Pruebas | backend **394**, app **176** | todas en verde |

## Rediseño v2 (terminado el 23 nov 2026)

El usuario pidió una reestructuración completa del diseño: claro, minimalista y pensado para
uso personal, no para un contador. Documentos:

- **[docs/rediseno/AUDITORIA.md](rediseno/AUDITORIA.md)**: hallazgos pantalla por pantalla con
  gravedad.
- **[docs/rediseno/PLAN.md](rediseno/PLAN.md)**: principios, nueva estructura de 4 pestañas,
  fases con su estado, diseño de la caché y la cola sin conexión, y trabajo posterior.
- El **prototipo aprobado** (HTML navegable con datos reales) está en `privado/prototipo-v2.html`,
  carpeta ignorada por git. Es la referencia visual de las fases que faltan.

| Fase | Estado |
|---|---|
| 0. Deshacer al borrar | Publicada |
| 1. Prototipo | Aprobado el 22 nov |
| 2. Sistema de diseño y tema claro | Publicada (1.11.0) |
| 3a. Lectura local de todo, precarga, aviso sin conexión | Publicada (1.11.0) |
| 3b. Cola para apuntar sin conexión | Publicada (1.12.0) |
| 3c. ETag y `GET /api/inicio` con próximos pagos | Publicada (1.13.0) |
| 4. Navegación de 4 pestañas e Inicio nuevo | Publicada (1.14.0) |
| 5. Movimientos | Publicada (1.15.0) |
| 6. Deudas (total real, proyección, «Te deben») | Publicada (1.17.0) |
| 7. Análisis | Publicada (1.18.0) |
| 8. Pantallas secundarias | Publicada (1.19.0) |
| 9. Pulido y versión 2.0.0 (también en el Mac) | Publicada (2.0.0) |

**Forma de trabajar acordada**: cada fase se prueba en el emulador (`prueba35b`, el usuario
inicia sesión) con los datos de producción, se publica (push a `main`) y se instala en el
teléfono. En el Mac se instala solo al terminar todo el rediseño.

**Pulido (fase 9)**: contraste de los textos ≥ 4,5:1 en los dos temas (prueba en
`test/contraste_test.dart`; el gris secundario del tema claro estaba en 2,8:1), cada pestaña con
su propio gestor de avisos (el «Deshacer» ya no tapa el «+») y los avisos de la hoja de Apuntar
dentro de la propia hoja.

**Lo siguiente**: investigar a fondo cómo registrar movimientos solos (Bancolombia
primero). La captura por notificaciones no ha funcionado en el uso real (ver PLAN, apartado 6).

## Registro automático de movimientos (en curso)

Planteamiento, cobertura medida y fases en **[REGISTRO-AUTOMATICO.md](REGISTRO-AUTOMATICO.md)**.

| Fase | Estado |
|---|---|
| A. Backend: bandeja, lectores de Bancolombia (correo, SMS, PDF), cruces y reglas | Publicada (V12) |
| B. App: bandeja «Por revisar» e importar el PDF | Publicada (2.1.0) |
| C. Tiempo real: SMS en Android y Apps Script de Gmail | Publicada (2.2.0) |
| D. Nu, Banco de Bogotá, Nequi | Pendiente |
| E. Pulido | Pendiente |

## Cuotas y abonos desde cualquier cuenta (2.6.0, 8 dic 2026)

Las cuotas de crédito y los abonos a deudas salían siempre del primer banco. Un crédito se suele
pagar pasando la plata a la cuenta del mismo banco y pagando desde allá, así que el saldo del
primer banco bajaba de más y el del otro no bajaba. Ahora:

- **Movimientos → Por pagar** muestra también las cuotas de crédito que vencen en el mes, con
  «Pagar» (cuenta principal) y «Pagar desde …» para las demás cuentas.
- En la pantalla del crédito, al marcar una cuota pagada se pregunta de qué cuenta salió.
- Al registrar un abono o un cobro de una deuda se elige la cuenta. Desde la bandeja, el abono
  queda en la cuenta del banco que avisó.

## La cuenta de cada movimiento y los traslados (2.5.0, 28 nov 2026)

Antes la app suponía la cuenta: una compra en efectivo bajaba el efectivo y todo lo demás iba al
primer banco, así que un ingreso en efectivo acababa en Bancolombia. Ahora:

- **Apuntar** pregunta dónde entró el ingreso, con qué se pagó la compra (cuentas y tarjetas) y
  de dónde salió un gasto ya pagado. En «Por pagar», además de «Pagar todo» (cuenta principal),
  hay «Pagar desde …» para cada otra cuenta.
- **Mover** (cuarta pestaña de Apuntar, y botón en «Mis cuentas»): plata entre cuentas propias.
  No es gasto ni ingreso; en Movimientos sale como «Sacaste efectivo», «Consignaste efectivo» o
  «A Nequi», sin signo, fuera de Entradas y Salidas.
- **Por revisar**: «Pagar un gasto fijo» (paga uno que ya estaba en el mes; el del mismo valor
  sale primero y viene propuesto solo) y «Entre mis cuentas». Los retiros ya no se descartan:
  llegan propuestos como traslado al efectivo, y las consignaciones en corresponsal, desde el
  efectivo. Lo registrado desde la bandeja queda en la cuenta del banco que avisó. La regla
  «Entre tus cuentas» (titular del extracto) propone traslado en vez de descartar.
- Lo apuntado antes sin cuenta sigue la regla de antes (ver `CambiosDeCuentas`).

## Mi plan (2.3.0, 25 nov 2026)

Cuánto sobra del sueldo cada mes después de pagar gastos fijos, deudas, créditos y el día a día,
y cuándo se alcanza cada meta de ahorro (`ServicioPlan`, `/api/plan`, pantalla `ui/plan/`). En
Inicio, la tarjeta «Mi plan». La meta puede llevar una foto elegida por el usuario, que se guarda
solo en el dispositivo (el repositorio es público); sin foto se dibuja un teléfono que se llena
con lo ahorrado.

## Cómo está hecho lo nuevo

- **Tema** (`app/lib/core/tema.dart`): tokens en `Colores` (ThemeExtension, claro y oscuro),
  `Espacio`, `Radios` y `Tipo` (Inter en pesos fijos 400–800, recortada al español, en `assets/fuentes/inter/`; cifras tabulares. Se eligió el 22 nov frente a Manrope, cuya variable salía en ExtraLight). El
  tema de Material se arma desde esos tokens. La elección Claro / Oscuro / Sistema vive en
  `estado/apariencia.dart` y hoy se cambia en Mi cuenta → Apariencia. Arranca en claro.
- **Componentes** (`app/lib/ui/comun/componentes.dart`): `CifraPrincipal`, `Importe`, `Panel`,
  `Seccion`, `Fila`, `FechaCorta`, `Etiqueta`, `CajaAviso`, `EstadoVacio`, `abrirHoja`.
  `Formato.pesos` muestra importes sin centavos. Las pantallas nuevas se arman con estas piezas.
- **Iconos** (`app/lib/ui/comun/iconos.dart`): Phosphor (MIT) con fuentes propias en
  `assets/iconos/`. El paquete `phosphor_flutter` no compila con Flutter 3.44. Los `IconData`
  deben ser `const`, porque si no la compilación de publicación falla al recortar los iconos.
- **Catálogo de componentes**: compilar con `--dart-define=CATALOGO=true` y entrar por Mi cuenta.
- **Deshacer** (`ui/comun/deshacer.dart`): `borrarConDeshacer` esconde el elemento
  (`ocultosProvider`) y borra en el servidor solo si el aviso de 5 s vence. Las listas filtran con
  `sinOcultos`.
- **Caché de lecturas** (`datos/cliente_api.dart`): cada GET correcto se guarda por usuario y
  ruta en `CacheLocal` (SharedPreferences) y se sirve con *stale-while-revalidate*. Tras un
  cambio hecho en la app, las lecturas van primero al servidor. Cada proveedor declara sus rutas
  con `ref.alActualizarse([...])` para repintarse cuando llega una versión nueva. La precarga de
  todas las secciones está en `estado/red.dart`, y la franja de estado en `ui/comun/aviso_red.dart`.
- **Cola sin conexión** (`datos/cola_pendientes.dart`): `ClienteApi.publicar(..., sinConexion:
  Superposicion(...))` encola si no hay red. La superposición hace que lo pendiente se vea en su
  lista con `_pendiente`, y se sincroniza en orden al volver la red. La app genera los UUID v7
  (`core/identificadores.dart`) y el backend acepta `id` opcional e idempotente en las altas de
  compras, gastos e ingresos (responde 409 `identificador_en_uso` si es de otro usuario).
- **ETag** (`api/ConfiguracionWeb.java`): todas las lecturas llevan huella; la app la guarda con
  cada copia (`CacheLocal`) y revalida con `If-None-Match`. Un `304` renueva la copia sin
  descargar ni repintar.
- **`GET /api/inicio`** (`servicio/ServicioInicio.java`): resumen del mes en curso, cuentas y
  próximos pagos (gastos pendientes, cuotas de crédito, deudas con fecha y el próximo sueldo, a
  30 días). En la app: `dominio/inicio.dart`, `inicioProvider` (en la precarga). La pantalla que
  lo usa llega en la fase 4. Las compras a crédito con corte pendiente aún no entran en los
  próximos pagos (el usuario registra la tarjeta como gasto del mes en que paga).

## Qué hace la app (funciones)

Pestañas (fase 4): **Inicio**, **Movimientos**, **Deudas** y **Análisis**. El avatar de Inicio
abre **Ajustes** (tema, secciones opcionales, Mis cuentas, Mi sueldo, gastos fijos, tarjetas y
Mi cuenta). **Transporte** y **Ahorro** son secciones opcionales, apagadas por defecto
(`estado/modulos.dart`); encendidas aparecen en Inicio, en «Más».

- **Inicio** (`ui/inicio/pantalla_inicio.dart`, lee `GET /api/inicio`): «Tienes hoy» (suma de
  las cuentas) con el cuadre frente a la app, días para cerrar el mes, un aviso en una frase
  (lo vencido o lo que falta pagar y cuánto queda hasta el sueldo), próximos pagos con «Mismo
  día», entró/salió del mes, las cuentas y el próximo sueldo. El «+» abre Apuntar: compra,
  ingreso o gasto fijo, siempre en el mes en curso. Los cálculos están en `DatosInicio`.
- **Movimientos** (`ui/movimientos/`, lee `GET /api/meses/{id}/movimientos`): Entró / Salió /
  Queda, «Por pagar este mes» con botón Pagar, filtro Todo / Entradas / Salidas, búsqueda sin
  tildes y la lista por día. Cada movimiento abre su detalle: corregir (ingresos y compras),
  «No lo he pagado» (gastos), eliminar con deshacer o ir a Deudas / Mi sueldo / Ahorro. El ⋮
  lleva a la pantalla del mes de antes (`/movimientos/mes`: sueldo base, gastos fijos, cierre)
  y al día a día (`/movimientos/dia`: tarjetas y compras detectadas).
- **Apuntar** (`ui/apuntar/hoja_apuntar.dart`): una sola hoja para compra, ingreso (con tipo)
  o gasto fijo (pagado o por pagar), con teclado numérico propio, sugerencias, categoría,
  medio de pago, fecha y nota. Se abre desde el «+» de Inicio y de Movimientos y funciona sin
  conexión: la cola guarda superposiciones en varias lecturas (`Superposicion.tambien`).
- Todas las hojas se abren por encima de la barra de pestañas (`useRootNavigator`).
- **Deudas** (`ui/deudas/pantalla_deudas.dart`, lee `GET /api/deudas/panorama`): «Debes en
  total» con créditos y deudas, barra por deuda, gráfica en escalones de cómo baja si se pagan
  solo las cuotas, «Terminas X en …», lista con progreso y próximo pago, y las saldadas
  plegadas. La tarjeta de crédito se registra como deuda de tipo tarjeta. «Te deben»: deudas
  con `aFavor`, cuyos abonos son cobros que entran al mes.
- **Análisis** (`ui/analisis/`, cálculos en `dominio/analisis.dart`): frases con lo importante
  del mes (la categoría que más pesa, mascota, suscripciones, lo pagado en deudas), «En qué se
  fue» en barras horizontales (gastos pagados y compras, sin deudas ni ahorro) y «Mes a mes» en
  barras agrupadas con el mes siguiente estimado (contorno punteado). Sale de los movimientos y
  de la serie de resúmenes; no usa endpoints propios.
- **Mi sueldo**: el próximo pago arriba, en grande y con «Ya me llegó»; los siguientes en una
  lista corta; las condiciones al final. **Sueldo automático** (V11, `sueldo_automatico` en
  `budget_months`): los meses llevados al presupuesto desde el sueldo se recalculan solos al
  cambiar la TRM o las condiciones; editar el sueldo a mano o «Ya me llegó» quitan la marca.
- **Mis cuentas** y **Gastos fijos** con el sistema de diseño (los gastos fijos se borran con
  deshacer). Transporte y Ahorro siguen como estaban (módulos opcionales).
- **Concurrencia**: la cuenta de AWS admite 10 ejecuciones simultáneas de Lambda. El cliente
  manda como mucho 4 peticiones a la vez y reintenta los 429 (`ClienteApi.maximoSimultaneas`).

- **Mes**: sueldo base, ingresos extra, gastos fijos con estado (pendiente/parcial/pagado),
  disponible hoy y saldo al cerrar. El mes presupuestal va **del 28 al 27**.
- **Diario**: compras del día a día por medio (efectivo, débito, crédito). Lo cargado a una
  tarjeta de crédito pesa en el mes en que vence su corte. Captura por notificaciones y SMS
  (`docs/CAPTURA-DE-PAGOS.md`), poco fiable en la práctica.
- **Deudas** con abonos, y **créditos** con cuadro de amortización y simulador de abonos.
- **Transporte**: calendario con festivos colombianos. El usuario ya no lo usa; pasará a módulo
  opcional.
- **Mis cuentas**: saldo real de cada banco, billetera y efectivo, comparado con el disponible.
- **Mi sueldo**: ingreso en dólares, TRM oficial automática, ventana de pago en días hábiles y
  «Ya me llegó».

## Pendiente y mejoras sugeridas

**Datos**: ver `CLAUDE.local.md` (privado).

**Errores conocidos** (se arreglan en el rediseño)

**App**
- No hay **cuentas por cobrar** ni **transferencias entre cuentas propias** (en el plan).
- Los saldos de **Mis cuentas** siguen a lo apuntado desde el 23 nov, pero todo lo que no es efectivo se carga a la cuenta principal: la app no sabe de qué banco salió cada cosa.
- Lo apuntado sin conexión no mueve el resumen del mes hasta que se sube.
- Del ROADMAP: volcado semanal de la base a S3, recordatorios de vencimientos, exportar a
  CSV/PDF y clave propia de firma para Android.

**Entorno**
- La cuenta de AWS está en el Free Plan por créditos y caduca hacia **diciembre de 2026**.
  Hay que decidir a dónde mover la API antes de esa fecha.
- Las pruebas del sueldo (`CalculadoraSueldoTest`, `SueldoEnDolaresTest`) usan como ejemplo un
  caso real: conviene anonimizarlas. **Nunca** poner cifras reales del usuario en código, pruebas
  ni commits: el repositorio es público (el clasificador de permisos ya bloqueó un push por eso).
- `docs/sueldo-falabella-2026-10.md` y `app/ios/` están sin versionar y no se usan.
- `app/.metadata` tiene un cambio local de Flutter sin versionar; no afecta.

## Datos y sincronización

Las convenciones para cuadrar la base con los bancos y la situación registrada son personales y
no van en el repositorio (que es público): están en `CLAUDE.local.md`, sin versionar, y en la
memoria del proyecto.

# API REST

Base: `https://api.axchisan.com` · en desarrollo `http://localhost:8080`

Documentación interactiva (OpenAPI) en `/docs`.

## Autenticación

Todos los endpoints salvo los marcados como públicos requieren la cabecera:

```
Authorization: Bearer <accessToken>
```

El **access token** dura 15 minutos. Cuando caduca, se renueva con el **refresh token**, que
dura 30 días y **rota en cada uso**: la respuesta de `/refresh` trae uno nuevo y el anterior
deja de servir.

> **El cliente debe guardar siempre el último refresh token recibido.** Si reenvía uno ya
> consumido, el servidor lo interpreta como un token robado y revoca la sesión completa.

### `GET /api/auth/registro-abierto` · público

```json
{ "abierto": false }
```

Indica si se admiten cuentas nuevas. La aplicación lo consulta antes de mostrar la pantalla de
acceso para ocultar la opción de crear cuenta en lugar de ofrecerla y que acabe en un error.

### `POST /api/auth/registro` · público

```json
{ "email": "duvan@axchisan.com", "password": "mínimo 8 caracteres", "nombre": "Duvan" }
```

**201 Created**

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "N2QxYzRlNmY4YTBiM2Q1...",
  "expiraEn": 900,
  "usuario": {
    "id": "0198f2c1-...",
    "email": "duvan@axchisan.com",
    "nombre": "Duvan",
    "moneda": "COP",
    "zonaHoraria": "America/Bogota"
  }
}
```

| Error | Estado | Cuándo |
|---|---|---|
| `datos_invalidos` | 400 | Correo mal formado o contraseña de menos de 8 caracteres |
| `email_ya_registrado` | 409 | Ya existe una cuenta con ese correo |
| `registro_cerrado` | 403 | Ya existe una cuenta y no se admiten más |

> **El registro se cierra solo.** Al ser una aplicación de uso personal, queda abierto mientras
> la base no tenga ninguna cuenta —para poder crear la primera— y se cierra en cuanto hay una.
> No hace falta acordarse de desactivarlo. La propiedad `app.registro.abierto` permite
> reabrirlo si alguna vez hiciera falta.

El correo se normaliza a minúsculas: `Duvan@Axchisan.com` y `duvan@axchisan.com` son la misma
cuenta.

### `POST /api/auth/login` · público

```json
{ "email": "duvan@axchisan.com", "password": "..." }
```

**200 OK** — misma estructura que el registro.

| Error | Estado | Cuándo |
|---|---|---|
| `credenciales_invalidas` | 401 | Correo o contraseña incorrectos |
| `demasiados_intentos` | 429 | 5 intentos fallidos; incluye cabecera `Retry-After` |

La respuesta es **idéntica** tanto si el correo no existe como si la contraseña es incorrecta,
para no revelar qué cuentas están registradas.

### `POST /api/auth/refresh` · público

```json
{ "refreshToken": "..." }
```

**200 OK** — nuevo par de tokens. El refresh token enviado queda invalidado.

| Error | Estado | Cuándo |
|---|---|---|
| `token_invalido` | 401 | No existe, caducó, fue revocado o **ya se había usado** |

### `POST /api/auth/logout` · público

```json
{ "refreshToken": "..." }
```

**204 No Content**. Revoca la sesión. Es público a propósito: permite cerrar sesión aunque el
access token ya haya caducado.

### `GET /api/auth/yo`

**200 OK**

```json
{
  "id": "0198f2c1-...",
  "email": "duvan@axchisan.com",
  "nombre": "Duvan",
  "moneda": "COP",
  "zonaHoraria": "America/Bogota"
}
```

### `PATCH /api/auth/password`

```json
{ "passwordActual": "…", "passwordNueva": "mínimo 8 caracteres" }
```

Devuelve una sesión nueva. **Revoca todas las demás**: si la contraseña se cambió por sospecha
de robo, dejar vivas las otras sesiones no serviría de nada.

Exige la contraseña actual para que a quien encuentre una sesión abierta en un dispositivo
desatendido no le baste con cambiarla para quedarse con la cuenta.

### `PATCH /api/auth/email`

```json
{ "password": "…", "emailNuevo": "nuevo@axchisan.com" }
```

También pide la contraseña, porque el correo es la otra mitad de las credenciales. Revoca el
resto de sesiones igual que el cambio de contraseña.

### `PATCH /api/auth/nombre`

```json
{ "nombre": "Duvan Andrés" }
```

No exige contraseña: el nombre no da acceso a nada.

### `GET /api/salud` · público

```json
{ "estado": "ok", "instante": "2026-08-02T11:31:03-05:00" }
```

## Formato de errores

```json
{ "error": "codigo_legible", "mensaje": "Descripción para mostrar al usuario" }
```

Los errores de validación añaden el detalle por campo:

```json
{
  "error": "datos_invalidos",
  "mensaje": "Revisa los datos enviados",
  "campos": { "email": "El correo no tiene un formato válido" }
}
```

## Aislamiento entre usuarios

El identificador de usuario se toma **siempre del token**, nunca de la URL ni del cuerpo de la
petición. No existe ningún endpoint que acepte un identificador de usuario como parámetro, así
que no hay forma de consultar datos ajenos manipulando una petición.

## Lecturas con `ETag`

Todas las respuestas `GET` de `/api/*` con sesión llevan `ETag` y `Cache-Control: private,
no-cache`. Si la petición envía `If-None-Match` con la huella que ya tiene, y nada cambió, el
servidor responde **`304 Not Modified`** sin cuerpo. La app guarda la huella junto a cada lectura
en su copia local y la usa al revalidar por detrás. La huella se calcula sobre la respuesta ya
generada (`ShallowEtagHeaderFilter`): ahorra la transferencia, no la consulta. En la web, CORS
expone `ETag` y admite `If-None-Match`.

## Inicio

### `GET /api/inicio`

Todo lo de la pantalla de Inicio en una petición, para no encadenar varias en el arranque en
frío. `fecha` (opcional, `aaaa-mm-dd`) permite ver cómo se veía otro día; la app no la envía.

```json
{
  "hoy": "2026-08-20",
  "periodo": "2026-08",
  "resumen": { "...": "el resumen mensual del mes en curso; ausente si no existe" },
  "cuentas": [ { "id": "…", "nombre": "Banco", "tipo": "BANCO", "saldo": 120000, "...": "…" } ],
  "proximosPagos": [
    { "tipo": "GASTO", "id": "…", "titulo": "Arriendo", "detalle": "Gasto fijo",
      "fecha": "2026-08-05", "monto": 500000, "ingreso": false, "vencido": true },
    { "tipo": "GASTO", "id": "…", "titulo": "Celular", "detalle": "Gasto fijo · este mes",
      "monto": 50000, "ingreso": false, "vencido": false },
    { "tipo": "SUELDO", "id": "…", "titulo": "Sueldo Empresa", "detalle": "1.000,00 USD",
      "fecha": "2026-09-01", "fechaHasta": "2026-09-07", "monto": 3900000, "ingreso": true,
      "vencido": false }
  ]
}
```

`proximosPagos` junta, hasta 30 días por delante:

| `tipo` | Qué entra |
|---|---|
| `GASTO` | Lo que falta pagar de los gastos del mes en curso (con o sin día fijo) y los del mes siguiente que tienen día dentro del horizonte. El día se ubica en el mes presupuestal: en noviembre (28 oct – 27 nov), «el 30» es el 30 de octubre |
| `CUOTA_CREDITO` | Cuotas sin pagar de los créditos activos, vencidas incluidas |
| `DEUDA` | Deudas activas con fecha límite: la cuota pactada, o el saldo si es un pago único |
| `SUELDO` | El próximo pago de cada sueldo en otra moneda que aún no se anotó como recibido, con su ventana (`fecha` a `fechaHasta`) |

Orden: lo vencido primero, luego lo del mes sin día fijo y después por fecha.

## Meses

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/meses` | Lista los meses, del más reciente al más antiguo |
| `POST` | `/api/meses` | Crea un mes copiando los gastos fijos y precalculando el transporte |
| `GET` | `/api/meses/{id}` | Devuelve un mes |
| `GET` | `/api/meses/periodo/{anio}/{mes}` | Busca por periodo |
| `GET` | `/api/meses/{id}/resumen` | **Estado financiero completo** |
| `GET` | `/api/meses/evolucion?anio=&mes=` | Serie histórica para las gráficas |
| `PATCH` | `/api/meses/{id}` | Cambia el sueldo o las notas |
| `POST` | `/api/meses/{id}/cerrar` · `/reabrir` | Congela o reabre el mes |
| `DELETE` | `/api/meses/{id}` | Elimina el mes y su contenido |

Crear un mes hace tres cosas de una vez: copia las plantillas activas como gastos, hereda del
mes anterior el sueldo y la configuración de transporte, y genera el calendario del mes con los
festivos ya descontados.

### El resumen mensual

```json
{
  "periodo": "2026-08",
  "ingresoBase": 3174000,
  "ingresoTotal": 3174000,
  "ingresoProyectado": 3174000,
  "gastoTotal": 1132000,
  "gastoPagado": 600000,
  "gastoPendiente": 532000,
  "abonosDeuda": 0,
  "aporteAhorro": 0,
  "disponibleHoy": 2574000,
  "saldoProyectado": 2042000,
  "deudaTotal": 0,
  "ahorroTotal": 0,
  "patrimonioNeto": 0,
  "comprasDelMes": 189640,
  "comprasInmediatas": 89640,
  "comprasACredito": 100000,
  "cortesTarjetaPendientes": 0,
  "cortesTarjetaPagados": 0,
  "porCategoria": [
    { "categoria": "VIVIENDA", "total": 600000, "porcentaje": 53.00 },
    { "categoria": "TRANSPORTE", "total": 142000, "porcentaje": 12.54 }
  ]
}
```

La distinción entre **`disponibleHoy`** y **`saldoProyectado`** es la métrica central:

- `disponibleHoy` = ingresos cobrados − todo lo que ya salió del bolsillo. Responde a «¿cuánto
  tengo ahora mismo?».
- `saldoProyectado` = ingresos previstos − todo lo que tiene destino este mes. Responde a
  «¿cómo cierra el mes?».

Ver solo el primero da la ilusión de tener dinero que en realidad ya está comprometido.

Lo que sale del bolsillo son cinco cosas, no dos: gastos pagados, abonos a deudas, aportes al
ahorro, compras del día a día pagadas en el acto y cortes de tarjeta ya saldados.

**`comprasACredito` es la excepción y no entra en ninguna de esas cifras.** Se compró este mes
pero el dinero sale cuando venza el corte, uno o dos meses después. Aparece en el resumen para
poder avisar, no para sumarlo.

### Ingresos adicionales

| Método | Ruta |
|---|---|
| `GET` · `POST` | `/api/meses/{id}/ingresos` |
| `PATCH` | `/api/meses/ingresos/{id}` (concepto, monto, fecha, recibido, tipo, notas, cuentaId) |
| `PATCH` | `/api/meses/ingresos/{id}/recibido?recibido=true` |
| `DELETE` | `/api/meses/ingresos/{id}` |

Un ingreso no cobrado suma a `ingresoProyectado` pero **no** a `ingresoTotal`. Cada ingreso
lleva `tipo` (`TRABAJO`, `FAMILIA`, `PRESTAMO`, `INTERESES`, `SALDO`, `OTRO`; por defecto
`OTRO`) y `notas` opcionales. Un `PRESTAMO` entra a la cuenta pero no es dinero ganado.
`cuentaId` (opcional) dice a qué cuenta entró; sin ella, a la cuenta principal.

### Movimientos del mes

`GET /api/meses/{id}/movimientos`: todo lo que entró y salió en el mes, en una lista del más
reciente al más antiguo, y lo que falta pagar. Usa las mismas reglas que el resumen: la suma
de los movimientos con `cuenta: true` es exactamente `disponibleHoy`.

`porPagar` trae los gastos con algo pendiente (`tipo: GASTO`) y, si el mes está abierto, las
cuotas de crédito que vencen en su mes calendario sin pagar (`tipo: CUOTA`, `id` de la cuota).
Una cuota se paga con `PUT /api/creditos/cuotas/{id}` (`pagada`, `fecha`, `monto` y `cuentaId`,
todos opcionales salvo `pagada`).

```json
{
  "mesId": "…", "periodo": "2026-08", "cerrado": false,
  "entro": 1050000, "salio": 595000, "queda": 455000,
  "porPagar": [
    { "id": "…", "nombre": "Internet", "categoria": "SERVICIOS", "monto": 70000,
      "pendiente": 70000, "vence": "2026-08-15", "fijo": true, "tipo": "GASTO" },
    { "id": "…", "nombre": "Cuota 1 · Banco Dos", "categoria": "DEUDA", "monto": 30000,
      "pendiente": 30000, "vence": "2026-08-16", "fijo": false, "tipo": "CUOTA" }
  ],
  "movimientos": [
    { "tipo": "COMPRA", "id": "…", "fecha": "2026-08-08", "titulo": "Zapatos",
      "categoria": "ROPA", "monto": -90000, "cuenta": false, "etiqueta": "CREDITO",
      "detalle": "Visa · se paga el 5 sep" }
  ]
}
```

| `tipo` | Qué es |
|---|---|
| `SUELDO` | El sueldo base: con la fecha de su pago anotado, o al empezar el mes |
| `INGRESO` | Un ingreso cobrado; `categoria` es su tipo |
| `GASTO` | Lo pagado de un gasto del mes, en la fecha del pago (`FIJO` si viene de una plantilla) |
| `COMPRA` | Una compra del día a día; a crédito lleva `cuenta: false` porque sale con el corte |
| `ABONO` | Un pago a una deuda imputado al mes |
| `CUOTA` | Una cuota de crédito pagada que vencía en el mes calendario |
| `AHORRO` | Aporte (negativo) o retiro (positivo) de una meta |
| `TARJETA` | Lo pagado este mes de compras a crédito anteriores, por tarjeta |

## Gastos

| Método | Ruta | Descripción |
|---|---|---|
| `GET` · `POST` | `/api/meses/{mesId}/gastos` | Lista o añade gastos |
| `PATCH` | `/api/gastos/{id}` | Modifica un gasto |
| `POST` | `/api/gastos/{id}/pagar` | Marca como pagado por completo |
| `POST` | `/api/gastos/{id}/pendiente` | Deshace el pago |
| `POST` | `/api/gastos/{id}/abonar` | Abono parcial |
| `DELETE` | `/api/gastos/{id}` | Elimina el gasto |

Cada gasto trae un campo **`editable`**. Los de origen `TRANSPORTE` y `DEUDA` los mantiene el
sistema y devuelven `409 gasto_no_editable` si se intentan modificar: el primero se cambia desde
el calendario y el segundo desde el módulo de deudas. Marcarlos como pagados sí está permitido.

| Error | Estado |
|---|---|
| `no_encontrado` | 404 |
| `mes_cerrado` | 409 |
| `gasto_no_editable` | 409 |
| `peticion_invalida` (abono mayor al saldo) | 400 |

### Gastos fijos en dólares

Una plantilla puede llevar `montoUsd` (p. ej. una suscripción de 20 USD). Su `montoDefault` y el
de los gastos pendientes que genera se calculan con la TRM de la fuente de ingreso en dólares y
se recalculan cuando esa TRM cambia; lo ya pagado no se toca. En `PATCH /api/plantillas/{id}`,
`montoUsd: 0` quita la conversión.

## Transporte

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/meses/{mesId}/transporte` | Resumen con el detalle día a día |
| `GET` | `/api/meses/{mesId}/transporte/configuracion` | Tarifa, días laborales y de karate |
| `GET` | `/api/meses/{mesId}/transporte/escenarios` | Proyecciones optimista, esperada y pesimista |
| `PATCH` | `/api/meses/{mesId}/transporte/configuracion` | Cambia los parámetros y recalcula |
| `PATCH` | `/api/meses/{mesId}/transporte/presupuesto` | Fija a mano lo que costará el mes; con `null` vuelve a mandar el calendario |
| `POST` | `/api/meses/{mesId}/transporte/regenerar` | Descarta los ajustes y propone de nuevo |
| `PATCH` | `.../dias/{diaId}/tipo` | Reclasifica un día |
| `PATCH` | `.../dias/{diaId}/pasajes` | Fija los pasajes a mano |
| `PATCH` | `.../dias/{diaId}/confirmar` | Marca el día como ya transcurrido |

**Todas las operaciones de escritura devuelven el resumen recalculado**, para que el cliente
actualice la pantalla con una sola petición.

Cambiar la tarifa **no** descarta los ajustes del calendario. Para reclasificar los días hay que
pasar `"regenerarClasificacion": true` o llamar a `/regenerar`.

## Compras del día a día

Los gastos sueltos: el agua, el chocorramo, la comisión del cajero. Van aparte de `/api/gastos`
porque su ciclo de vida es distinto: una compra ya ocurrió y ya se pagó. No tiene estado
pendiente ni abonos parciales. Lo único que varía es **de dónde salió el dinero**.

| Método | Ruta | Descripción |
|---|---|---|
| `GET` · `POST` | `/api/meses/{id}/compras` | Compras del mes con sus totales, y registro |
| `PATCH` · `DELETE` | `/api/compras/{id}` | Modifica o elimina |

```json
{
  "descripcion": "Perfume",
  "monto": 100000,
  "categoria": "CUIDADO_PERSONAL",
  "fecha": "2026-08-14",
  "medio": "CREDITO",
  "tarjetaId": "01a0..."
}
```

`medio` es `EFECTIVO`, `DEBITO` o `CREDITO`. Con crédito la tarjeta es obligatoria: sin ella no
habría forma de saber cuándo vence.

La fecha tiene que caer dentro del mes en que se registra. Sin esa comprobación sería fácil
apuntar en agosto algo comprado en septiembre, y el mes de pago saldría mal en silencio.

La respuesta añade dos campos calculados: `periodoPago` (`aaaa-mm`, el mes del que sale el
dinero) y `vencimiento` (la fecha exacta).

## Tarjetas

| Método | Ruta | Descripción |
|---|---|---|
| `GET` · `POST` | `/api/tarjetas` | Lista o registra |
| `PATCH` · `DELETE` | `/api/tarjetas/{id}` | Modifica, o archiva si ya tiene compras |

Una tarjeta de crédito necesita `diaCorte` y `diaPago`, ambos entre 1 y 28 para que el día
exista en todos los meses. El tipo no se puede cambiar después: las compras ya registradas
calcularon su mes de pago con ese ciclo.

### El ciclo de facturación

Con corte el 15 y pago el 4:

| Compra | Corte | Se paga |
|---|---|---|
| 14 de agosto | 15 de agosto | 4 de septiembre |
| 15 de agosto | 15 de agosto | 4 de septiembre |
| 16 de agosto | 15 de septiembre | 4 de **octubre** |

Dos días de diferencia desplazan el pago un mes entero. Es exactamente el cálculo que sale mal
cuando se hace de memoria, y la razón de que lo haga el servidor en vez de pedir el mes.

El mes de pago se **guarda** con la compra en lugar de recalcularse al vuelo. Así se puede
sumar en una consulta, y sobre todo congela el resultado: si algún día cambia el día de corte,
las compras ya hechas conservan el mes en el que realmente se pagaron.

### Cortes

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/cortes/{aaaa-mm}` | Lo que vence ese mes, por tarjeta |
| `PUT` | `/api/cortes/{aaaa-mm}/tarjetas/{id}` | Marca el corte entero como pagado |

Un corte reúne compras de meses distintos: lo que vence en octubre son las del 16 de agosto en
adelante y hasta el 15 de septiembre. Por eso no se puede sacar mirando un solo mes.

Se salda entero, no compra por compra: el banco tampoco cobra por partes.

## Deudas

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/deudas?soloActivas=false` | Lista las deudas |
| `GET` | `/api/deudas?periodo=2026-08` | Solo las que tenían que ver con ese mes |
| `POST` | `/api/deudas` | Registra una deuda |
| `GET` · `PATCH` · `DELETE` | `/api/deudas/{id}` | Consulta, modifica o elimina |
| `GET` · `POST` | `/api/deudas/{id}/abonos` | Historial y registro de abonos (`monto`, `fecha`, `mesId`, `nota`, `cuentaId`) |
| `DELETE` | `/api/deudas/abonos/{id}` | Elimina un abono y devuelve el saldo |

Al abonar, el saldo baja; al llegar a cero la deuda se marca inactiva y deja de contar en
`deudaTotal`. Un abono mayor al saldo se rechaza con `400`.

Los abonos **no** generan un gasto en el mes: se contabilizan aparte en `abonosDeuda` del
resumen. Crear además un gasto los contaría dos veces.

### Plan de pagos de una deuda

| Método | Ruta | Qué hace |
|---|---|---|
| `GET` | `/api/deudas/{id}/plan` | Las cuotas programadas (`fecha`, `monto`) |
| `PUT` | `/api/deudas/{id}/plan` | Las reemplaza; `[]` las quita |

Sirve para lo que no cobra lo mismo cada mes, como los mínimos de una tarjeta que bajan al
terminar las cuotas de un avance. Si una deuda tiene plan, «Mi plan» usa esas cuotas (las que no
han vencido) en lugar de la cuota mensual.

### Panorama: todo lo que se debe

`GET /api/deudas/panorama`: créditos activos (su capital según la primera cuota sin pagar) y
deudas activas, sumados en `total`, con la proyección de lo que se deberá **al empezar cada
mes** si se pagan solo las cuotas (el primer punto es hoy).

- Un crédito baja según su cuadro.
- Una deuda con `cuotaSugerida` baja esa cuota cada mes (con su interés mensual, si lo tiene),
  desde el mes de su `fechaLimite` o el siguiente. Con fecha y sin cuota es un pago único. Sin
  ninguna de las dos lleva `sinPlan: true`, no baja y `terminaTodoEn` queda vacío.

Cada parte trae `saldo`, `progreso` (0–1), `terminaEn`, `proximoPago`, `proximoMonto` y, en los
créditos, `cuotas` («Cuota 4 de 18»). `saldadas` lista lo ya pagado. `fecha` (opcional) permite
calcularlo como otro día.

`deudaTotal` del resumen mensual suma ahora deudas **y** el capital de los créditos.

**Te deben.** Una deuda creada con `"aFavor": true` es algo que otra persona le debe al
usuario. No suma a `total` ni a `deudaTotal`; va en `teDeben` y `totalTeDeben` del panorama.
Sus abonos son cobros: suman a `ingresoTotal` del mes (no a `abonosDeuda`) y en movimientos
salen como «X te pagó», en positivo.

### Deudas de un mes

Una deuda no pertenece a un mes: se contrae un día y se arrastra hasta saldarla. Pero listarlas
todas siempre hacía que las de agosto, ya pagadas, siguieran apareciendo en septiembre como si
aún se debieran, mezcladas con las de verdad.

Con `?periodo=aaaa-mm` se devuelven solo las que tenían algo que ver con ese mes. Una deuda
cuenta si ya existía al terminarlo y, además, se cumple una de dos:

- seguía debiéndose a esas alturas, o
- se abonó algo durante ese mes.

Lo segundo es lo que conserva en agosto las deudas que se saldaron en agosto: el mes en que se
pagaron es justamente donde tiene sentido verlas.

Con el filtro activo, `saldo`, `porcentajePagado` y `activa` se reconstruyen **al cierre de ese
mes**, no a día de hoy. Al consultar agosto interesa lo que se debía en agosto; mostrar el
saldo actual haría que una deuda saldada apareciera en cero en el mes en que aún se debía
entera.

## Ahorro

| Método | Ruta | Descripción |
|---|---|---|
| `GET` · `POST` | `/api/ahorro/metas` | Lista o crea metas |
| `PATCH` · `DELETE` | `/api/ahorro/metas/{id}` | Modifica o elimina |
| `GET` · `POST` | `/api/ahorro/metas/{id}/movimientos` | Aportes y retiros |
| `DELETE` | `/api/ahorro/movimientos/{id}` | Elimina y revierte el saldo |
| `GET` | `/api/ahorro/distribucion/{mesId}` | **Sugiere el reparto del disponible** |

Tipos de asignación:

| Tipo | Base del cálculo |
|---|---|
| `MONTO_FIJO` | Cantidad fija |
| `PORCENTAJE_INGRESO` | Porcentaje del ingreso del mes |
| `PORCENTAJE_SOBRANTE` | Porcentaje de lo que queda tras gastos y deudas |

Las de tipo `PORCENTAJE_SOBRANTE` se aplican **en cascada por prioridad**: dos metas al 50% del
sobrante se llevan el 50% y luego el 50% del resto (el 25%), no el 100% entre las dos.

`/distribucion` es una **sugerencia y no mueve dinero**; para materializarla hay que registrar
los movimientos.

## Cuentas

| Método | Ruta | Descripción |
|---|---|---|
| `GET` · `POST` | `/api/cuentas` | Lista o registra una cuenta (`BANCO`, `BILLETERA`, `EFECTIVO`) |
| `PATCH` · `DELETE` | `/api/cuentas/{id}` | Anota el saldo de hoy, renombra, archiva o elimina |

Cada cuenta parte de la cifra que mostraba el banco cuando se anotó (`saldoAnotado`, el día
`saldoAl`, en el instante `anotadoEn`) y sigue a lo que se apunta después (`cambio`): `saldo` es
lo que debería haber hoy. Los ingresos, las compras, los pagos de gastos, las cuotas de crédito y
los abonos a deudas pueden decir su cuenta (`cuentaId` al crearlos, al pagar o al abonar) y
entonces mueven esa. Lo que no la dice sigue la
regla de antes: las compras en efectivo mueven la cuenta de efectivo; las compras con débito, los
gastos pagados, los ingresos recibidos (salvo el saldo con que abre el mes), los pagos de sueldo,
los abonos y cobros, las cuotas y los movimientos de ahorro mueven la cuenta principal (el primer
banco). Una compra con `cuentaId` toma el medio de la cuenta (efectivo o débito). Anotar el saldo
real pone el cambio en cero. La app suma las cuentas activas y la compara con el `disponibleHoy`
del mes para avisar de lo que falta por registrar.

### Traslados entre cuentas propias

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/traslados` | `origenId`, `destinoId`, `monto`, `fecha`, `nota`; `id` opcional (sin conexión) |
| `DELETE` | `/api/traslados/{id}` | |

Sacar del cajero, consignar el efectivo o pasar del banco a la billetera. No es gasto ni
ingreso: el `disponibleHoy` no cambia, solo el saldo de las dos cuentas (por la fecha, como los
pagos: lo de antes de anotar el saldo no lo mueve). En los movimientos del mes sale como
`TRASLADO`, con `cuenta: false`, el monto en positivo y el detalle «Origen → Destino».

## Sueldo en otra moneda

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/sueldo` | Fuentes de ingreso con sus próximos pagos y los ya recibidos. Antes pone al día la TRM de las que la toman automáticamente |
| `POST` | `/api/sueldo` | Registra una fuente. Sin `trm`, toma la oficial del día |
| `PATCH` · `DELETE` | `/api/sueldo/{id}` | Modifica condiciones, medio, costos o TRM. Escribir `trm` la fija (`trmAutomatica: false`) |
| `GET` | `/api/sueldo/trm` | TRM oficial vigente hoy (503 si datos.gov.co no responde) |
| `GET` | `/api/sueldo/{id}/proyeccion?desde=aaaa-mm&pagos=6` | Próximos pagos |
| `POST` | `/api/sueldo/{id}/pagos` | Lo que llegó: `{mesDePago, montoPesos, fecha}`. Calcula la tasa efectiva y lo pone como sueldo base del mes en que entró |
| `DELETE` | `/api/sueldo/{id}/pagos/{aaaa-mm}` | Borra lo anotado de un pago |
| `POST` | `/api/sueldo/{id}/llevar-al-presupuesto?desde=aaaa-mm&pagos=3` | Pone cada pago proyectado como sueldo base de su mes. No toca los meses cerrados ni los pagos ya recibidos |

Reglas del cálculo (`sueldo/CalculadoraSueldo`):

- Cada pago cubre el mes anterior y llega en los primeros `diasHabilesPago` días hábiles, más
  `diasTolerancia` de margen. Se saltan fines de semana y festivos colombianos.
- Si se empieza a mitad de mes, esos días van al pago del primer mes completo. Un mes incompleto
  se prorratea por días del calendario: empezar el 23 de un mes de 31 días cobra 9/31 del
  mensual.
- Pesos = (USD − comisión % − comisión fija) × TRM × (1 − descuento de cambio %) − costo de
  retiro, redondeado hacia abajo. Por PayPal se usan 5,4 % + 0,30 USD, un 3,5 % de cambio y
  3.500 de retiro; por transferencia directa, nada.
- La TRM se consulta en `datos.gov.co/resource/32sa-8pi3.json` (Superfinanciera) una vez al día,
  eligiendo el registro cuya vigencia cubre la fecha: los viernes se publica una sola para el
  fin de semana.

## Movimientos detectados (registro automático)

La bandeja «Por revisar»: avisos del banco y extractos que se convierten en propuestas. Nada se
registra solo. Ver [REGISTRO-AUTOMATICO.md](REGISTRO-AUTOMATICO.md).

| Método | Ruta | Qué hace |
|---|---|---|
| `GET` | `/api/detectados?estado=PENDIENTE` | La bandeja; `estado` se puede repetir |
| `POST` | `/api/detectados/avisos` | Recibe un aviso (`origen`: `CORREO`, `SMS` o `NOTIFICACION`; `texto`) |
| `POST` | `/api/detectados/extractos` | Importa el PDF «Movimientos» de Bancolombia (`pdf` en base64) |
| `POST` | `/api/detectados/{id}/aceptar` | Lo registra: `destino` (`COMPRA`, `GASTO`, `INGRESO`, `ABONO`, `PAGO`, `TRASLADO`), `descripcion`, `categoria`, `tipoIngreso`, `medio`, `deudaId`, `gastoId`, `cuentaId`, `mesId` y `siempre` |
| `GET` | `/api/detectados/{id}/por-pagar` | Gastos del mes del movimiento con algo por pagar, los del mismo valor primero |
| `POST` | `/api/detectados/{id}/descartar` | Lo saca de la bandeja (`motivo` opcional; `siempre` crea una regla que descarta lo siguiente de ahí) |
| `POST` | `/api/detectados/{id}/ya-registrado` | Ya estaba apuntado |
| `POST` | `/api/detectados/{id}/reabrir` | Lo devuelve a la bandeja |
| `GET` · `POST` | `/api/detectados/reglas` | Reglas para contrapartes conocidas |
| `DELETE` | `/api/detectados/reglas/{id}` | |

```json
{
  "resultado": "NUEVO",
  "detectado": {
    "id": "…", "origen": "SMS", "banco": "BANCOLOMBIA", "clase": "COMPRA",
    "monto": -12500.00, "fecha": "2026-08-14", "hora": "18:05:00",
    "cuenta": "4321", "contraparte": "TIENDA LA ESQUINA", "referencia": null,
    "estado": "PENDIENTE", "motivo": null,
    "sugerenciaDestino": "COMPRA", "sugerenciaCategoria": null, "sugerenciaNombre": null
  }
}
```

- `PAGO` paga un gasto que ya estaba en el mes (`gastoId`; si falta, el sugerido): si lo que
  salió alcanza queda pagado, si es menos es un abono y si es más el gasto sube a lo pagado.
  `TRASLADO` lo registra entre la cuenta del banco que avisó (`cuentaId`/`cuentaNombre` en la
  bandeja) y otra cuenta propia (`cuentaId` al aceptar; si falta, la sugerida). Todo lo que se
  registra desde la bandeja queda en la cuenta del banco que avisó.
- Sugerencias sin regla: un retiro o una consignación en corresponsal se proponen como
  `TRASLADO` con el efectivo; lo que sale por lo mismo que falta de un gasto del mes, como su
  `PAGO`. Al pedir la bandeja se recalculan para lo pendiente que no viene de una regla.
- `resultado`: `NUEVO` (201), `REPETIDO` (ese mismo aviso ya había llegado) o `IGNORADO` (no
  es un movimiento: un código, un pago rechazado, activar la tarjeta…).
- `estado` al llegar: `PENDIENTE`; `DUPLICADO` si el mismo movimiento ya llegó por otro canal
  (mismo banco, signo e importe exacto, a un día como mucho; cada original se empareja con un
  solo aviso de cada canal); `YA_REGISTRADO` si coincide con algo apuntado en la app;
  `DESCARTADO` por una regla, por ser intereses o un retiro de cajero; `NO_RECONOCIDO` si no
  encaja en ninguna plantilla (se guarda para revisar la plantilla).
- El extracto devuelve un resumen: `leidos`, `yaEstaban` (importarlo dos veces no repite nada),
  `pendientes`, `duplicados`, `yaRegistrados`, `descartados`, `anteriores`, `desde` y `hasta`.
  Solo se importa desde el último día en que se anotó el saldo del banco principal (lo anterior
  ya se cuadró a mano); sin cuentas, desde una semana antes del mes en curso. Si el PDF trae el
  nombre del titular, se crea una regla que descarta las transferencias entre sus cuentas.
- Aceptar crea la compra (débito o efectivo, nunca crédito), el gasto ya pagado, el ingreso
  recibido o el abono, en el mes de la fecha del movimiento, y lo deja `ACEPTADO`. El signo
  manda: lo que entró no puede ser compra ni gasto, y lo que salió no puede ser ingreso; un
  abono a una deuda «a favor» es un cobro y tiene que ser plata que entra. Con `siempre`, la
  regla se guarda por la referencia (cuenta, llave o celular) o, si no hay, por la contraparte,
  y solo sugiere a movimientos de la misma dirección.
- Una regla (`campo`: `REFERENCIA` o `CONTRAPARTE`; `accion`: `DESCARTAR` o `SUGERIR` con
  `destino` `GASTO`/`COMPRA`/`INGRESO`/`ABONO`, `categoria` y `nombre`) se aplica también a lo que
  ya estaba pendiente. La referencia compara sin espacios; la contraparte, por contenido y sin
  tildes ni mayúsculas.

## Ingesta: avisos que llegan solos

El teléfono (al recibir un SMS del banco) y el script de Gmail envían avisos sin la sesión, con
una **clave de ingesta** propia en la cabecera `X-Clave-Ingesta`. La clave solo sirve para
enviar avisos, se puede revocar y en la base solo se guarda su huella SHA-256.

| Método | Ruta | Qué hace |
|---|---|---|
| `POST` | `/api/ingesta/avisos` | Con `X-Clave-Ingesta`: `{"avisos": [{"origen": "SMS", "texto": "…"}]}`, hasta 200 |
| `POST` | `/api/detectados/avisos/lote` | Lo mismo con la sesión (el historial de SMS que manda la app) |
| `GET` · `POST` | `/api/ingesta/claves` | Lista las claves activas o crea una (`nombre`); la clave se ve solo en la respuesta |
| `DELETE` | `/api/ingesta/claves/{id}` | Revoca una clave |

Responde `{"nuevos", "repetidos", "ignorados", "noReconocidos"}`. Sin clave o con una revocada,
401. Un aviso repetido no se duplica, y el mismo movimiento por SMS y por correo queda como
`DUPLICADO` del primero.

## Mi plan

| Método | Ruta | Qué hace |
|---|---|---|
| `GET` | `/api/plan?meses=12` | Lo que entra, lo que sale y lo que sobra mes a mes, y cuándo se alcanza cada meta |
| `PATCH` | `/api/plan/ajustes` | `{"gastoDiario": 350000}` fija el día a día; `null` vuelve a la estimación |

Para cada mes presupuestal desde el actual: `ingreso` (el sueldo del mes; si el mes no existe, el
que proyecta la fuente en dólares con la TRM de hoy, `ingresoEstimado`), `fijos` (los gastos del
mes o, si no existe, las plantillas activas), `pagos` (cuotas de créditos según su cuadro y de
deudas según su plan, por mes calendario), `diario` y `sobra`. Del mes en curso (`actual`) solo
cuenta lo que falta: el disponible de hoy menos lo pendiente y la parte del día a día hasta el 27.

El día a día estimado es la mediana de las compras al contado de los tres meses cerrados
anteriores. Las metas con `metaMonto` reparten lo que sobra por prioridad desde el mes siguiente
(monto fijo, porcentaje del ingreso o de lo que sobra) y dicen `alcanzaEn` y `alcanzaEnConTodo`
(apartando todo lo que sobra).

## Festivos

| Método | Ruta |
|---|---|
| `GET` | `/api/festivos/{anio}` |
| `GET` | `/api/festivos/{anio}/{mes}` |

```json
[
  {
    "fecha": "2026-08-17",
    "diaSemana": "MONDAY",
    "nombre": "Asunción de la Virgen",
    "tipo": "TRASLADADO",
    "fechaOriginal": "2026-08-15",
    "trasladado": true
  }
]
```

Devuelve **18 celebraciones**, que pueden ocupar solo 17 días cuando dos coinciden — ver
[FESTIVOS-Y-TRANSPORTE.md](FESTIVOS-Y-TRANSPORTE.md).

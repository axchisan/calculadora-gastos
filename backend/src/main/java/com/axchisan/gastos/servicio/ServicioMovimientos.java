package com.axchisan.gastos.servicio;

import com.axchisan.gastos.dominio.AbonoDeuda;
import com.axchisan.gastos.dominio.Compra;
import com.axchisan.gastos.dominio.CuotaCredito;
import com.axchisan.gastos.dominio.FuenteIngreso;
import com.axchisan.gastos.dominio.Gasto;
import com.axchisan.gastos.dominio.Ingreso;
import com.axchisan.gastos.dominio.MedioPago;
import com.axchisan.gastos.dominio.MesPresupuestal;
import com.axchisan.gastos.dominio.MovimientoAhorro;
import com.axchisan.gastos.dominio.OrigenGasto;
import com.axchisan.gastos.dominio.PagoRecibido;
import com.axchisan.gastos.dominio.TipoIngreso;
import com.axchisan.gastos.dominio.TipoMovimientoAhorro;
import com.axchisan.gastos.repositorio.AbonoDeudaRepository;
import com.axchisan.gastos.repositorio.CompraRepository;
import com.axchisan.gastos.repositorio.CuentaRepository;
import com.axchisan.gastos.repositorio.CuotaCreditoRepository;
import com.axchisan.gastos.repositorio.FuenteIngresoRepository;
import com.axchisan.gastos.repositorio.GastoRepository;
import com.axchisan.gastos.repositorio.IngresoRepository;
import com.axchisan.gastos.repositorio.MesPresupuestalRepository;
import com.axchisan.gastos.repositorio.MovimientoAhorroRepository;
import com.axchisan.gastos.repositorio.PagoRecibidoRepository;
import com.axchisan.gastos.repositorio.TrasladoRepository;
import com.axchisan.gastos.dominio.Cuenta;
import com.axchisan.gastos.dominio.Traslado;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Todo lo que entró y salió en un mes, en una sola lista.
 *
 * <p>Antes había que mirar cuatro sitios para saber a dónde se fue el dinero: el mes (sueldo,
 * ingresos y gastos fijos), el día a día, las deudas y los créditos. Aquí se juntan con las mismas
 * reglas que usa el resumen, de modo que lo que suma la lista es exactamente el disponible del mes.
 */
@Service
public class ServicioMovimientos {

    private final MesPresupuestalRepository meses;
    private final IngresoRepository ingresos;
    private final GastoRepository gastos;
    private final CompraRepository compras;
    private final AbonoDeudaRepository abonos;
    private final CuotaCreditoRepository cuotas;
    private final MovimientoAhorroRepository ahorro;
    private final FuenteIngresoRepository fuentes;
    private final PagoRecibidoRepository pagosRecibidos;
    private final ServicioResumen resumen;
    private final CuentaRepository cuentas;
    private final TrasladoRepository traslados;

    public ServicioMovimientos(MesPresupuestalRepository meses, IngresoRepository ingresos,
                               GastoRepository gastos, CompraRepository compras,
                               AbonoDeudaRepository abonos, CuotaCreditoRepository cuotas,
                               MovimientoAhorroRepository ahorro, FuenteIngresoRepository fuentes,
                               PagoRecibidoRepository pagosRecibidos, ServicioResumen resumen,
                               CuentaRepository cuentas, TrasladoRepository traslados) {
        this.cuentas = cuentas;
        this.traslados = traslados;
        this.meses = meses;
        this.ingresos = ingresos;
        this.gastos = gastos;
        this.compras = compras;
        this.abonos = abonos;
        this.cuotas = cuotas;
        this.ahorro = ahorro;
        this.fuentes = fuentes;
        this.pagosRecibidos = pagosRecibidos;
        this.resumen = resumen;
    }

    /** De dónde sale cada movimiento: decide qué se puede hacer con él en la app. */
    public enum TipoMovimiento {
        SUELDO, INGRESO, GASTO, COMPRA, ABONO, CUOTA, AHORRO, TARJETA,
        /** Plata entre cuentas propias: se ve, pero no entra ni sale del mes. */
        TRASLADO
    }

    /**
     * Una línea de la lista.
     *
     * @param id          del ingreso, gasto, compra, abono, cuota o movimiento de ahorro; en el
     *                    sueldo, la fuente (o null si es el sueldo puesto a mano)
     * @param categoria   la categoría del gasto o de la compra, o el tipo del ingreso
     * @param monto       positivo si entra, negativo si sale
     * @param cuenta      si suma al disponible del mes; una compra a crédito sale después
     * @param etiqueta    marca breve: FIJO, PRESTAMO, CREDITO
     * @param detalle     una frase corta bajo el título: «Se paga el 4 dic», «Falta $20.000»
     * @param cuentaId    la cuenta de la que salió o a la que entró, si se dijo
     */
    public record Movimiento(TipoMovimiento tipo, UUID id, LocalDate fecha, String titulo,
                             String categoria, BigDecimal monto, boolean cuenta, String etiqueta,
                             String detalle, String notas, OffsetDateTime creado,
                             UUID cuentaId) {

        public Movimiento(TipoMovimiento tipo, UUID id, LocalDate fecha, String titulo,
                          String categoria, BigDecimal monto, boolean cuenta, String etiqueta,
                          String detalle, String notas, OffsetDateTime creado) {
            this(tipo, id, fecha, titulo, categoria, monto, cuenta, etiqueta, detalle, notas,
                    creado, null);
        }
    }

    /**
     * Algo del mes que falta pagar: un gasto ({@code GASTO}) o la cuota de un crédito
     * ({@code CUOTA}), que se pagan por caminos distintos.
     */
    public record PorPagar(UUID id, String nombre, String categoria, BigDecimal monto,
                           BigDecimal pendiente, LocalDate vence, boolean fijo, String tipo) {

        public PorPagar(UUID id, String nombre, String categoria, BigDecimal monto,
                        BigDecimal pendiente, LocalDate vence, boolean fijo) {
            this(id, nombre, categoria, monto, pendiente, vence, fijo, "GASTO");
        }
    }

    /**
     * @param entro  sueldo e ingresos ya cobrados (igual que en el resumen)
     * @param salio  todo lo que ya salió del bolsillo
     * @param queda  el disponible del mes: {@code entro − salio}
     */
    public record MovimientosDelMes(UUID mesId, YearMonth periodo, boolean cerrado,
                                    BigDecimal entro, BigDecimal salio, BigDecimal queda,
                                    List<PorPagar> porPagar, List<Movimiento> movimientos) {
    }

    @Transactional(readOnly = true)
    public MovimientosDelMes del(UUID usuarioId, UUID mesId) {
        MesPresupuestal mes = meses.buscarDelUsuario(usuarioId, mesId)
                .orElseThrow(() -> new RecursoNoEncontrado("el mes", mesId));
        ResumenMensual r = resumen.del(usuarioId, mesId);
        YearMonth periodo = mes.periodo();
        LocalDate inicio = ServicioInicio.vencimientoEn(periodo, 28);

        Map<UUID, String> nombres = new java.util.HashMap<>();
        for (Cuenta c : cuentas.listarDelUsuario(usuarioId)) {
            nombres.put(c.getId(), c.getNombre());
        }

        List<Movimiento> lista = new ArrayList<>();
        lista.addAll(sueldo(usuarioId, mes, inicio));
        lista.addAll(ingresosCobrados(mesId, nombres));
        List<PorPagar> porPagar = new ArrayList<>();
        lista.addAll(gastosPagados(mes, inicio, porPagar, nombres));
        lista.addAll(comprasDelMes(mesId, nombres));
        lista.addAll(trasladosEntre(usuarioId, inicio, inicio.plusMonths(1).minusDays(1)));
        lista.addAll(abonosDelMes(mesId, nombres));
        lista.addAll(cuotasPagadas(usuarioId, periodo, nombres));
        if (!mes.isCerrado()) {
            porPagar.addAll(cuotasPorPagar(usuarioId, periodo));
        }
        lista.addAll(movimientosDeAhorro(mesId));
        lista.addAll(tarjetasPagadas(usuarioId, periodo));

        lista.sort(Comparator.comparing(Movimiento::fecha).reversed()
                .thenComparing(Movimiento::creado,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        porPagar.sort(Comparator.comparing(PorPagar::vence,
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(PorPagar::nombre));

        BigDecimal entro = r.ingresoTotal();
        return new MovimientosDelMes(mesId, periodo, mes.isCerrado(), entro,
                entro.subtract(r.disponibleHoy()), r.disponibleHoy(), porPagar, lista);
    }

    /**
     * El sueldo base del mes. Si llegó por un pago anotado («Ya me llegó»), sale con su fecha;
     * lo que no se explique con pagos anotados aparece al empezar el mes.
     */
    private List<Movimiento> sueldo(UUID usuarioId, MesPresupuestal mes, LocalDate inicio) {
        List<Movimiento> resultado = new ArrayList<>();
        BigDecimal restante = mes.getIngresoBase();
        if (restante.signum() <= 0) {
            return resultado;
        }
        for (FuenteIngreso fuente : fuentes.listarDelUsuario(usuarioId)) {
            for (PagoRecibido pago : pagosRecibidos.deLaFuente(fuente.getId())) {
                if (!ServicioInicio.periodoDe(pago.getFecha()).equals(mes.periodo())
                        || pago.getMontoPesos().compareTo(restante) > 0) {
                    continue;
                }
                restante = restante.subtract(pago.getMontoPesos());
                resultado.add(new Movimiento(TipoMovimiento.SUELDO, fuente.getId(),
                        pago.getFecha(), "Sueldo " + fuente.getNombre(), "SUELDO",
                        pago.getMontoPesos(), true, null,
                        pago.getMontoOriginal().stripTrailingZeros().toPlainString() + " "
                                + fuente.getMoneda(),
                        null, pago.getCreatedAt()));
            }
        }
        if (restante.signum() > 0) {
            resultado.add(new Movimiento(TipoMovimiento.SUELDO, null, inicio, "Sueldo del mes",
                    "SUELDO", restante, true, null, null, null, null));
        }
        return resultado;
    }

    private List<Movimiento> ingresosCobrados(UUID mesId, Map<UUID, String> nombres) {
        return ingresos.listarDelMes(mesId).stream()
                .filter(Ingreso::isRecibido)
                .map(i -> new Movimiento(TipoMovimiento.INGRESO, i.getId(), i.getFecha(),
                        i.getConcepto(), i.getTipo().name(), i.getMonto(), true,
                        i.getTipo() == TipoIngreso.PRESTAMO ? "PRESTAMO" : null,
                        nombreDe(i.getCuentaId(), nombres, null),
                        i.getNotas(), i.getCreatedAt(), i.getCuentaId()))
                .toList();
    }

    /** El nombre de la cuenta para el detalle de la línea; si no se dijo, {@code siNo}. */
    private static String nombreDe(UUID cuentaId, Map<UUID, String> nombres, String siNo) {
        return cuentaId == null ? siNo : nombres.getOrDefault(cuentaId, siNo);
    }

    /** Lo que se movió entre cuentas propias en el periodo del mes (del 28 al 27). */
    private List<Movimiento> trasladosEntre(UUID usuarioId, LocalDate desde, LocalDate hasta) {
        return traslados.entre(usuarioId, desde, hasta).stream()
                .map((Traslado t) -> new Movimiento(TipoMovimiento.TRASLADO, t.getId(),
                        t.getFecha(), ServicioTraslados.titulo(t), "TRASLADO", t.getMonto(),
                        false, null,
                        t.getOrigen().getNombre() + " → " + t.getDestino().getNombre(),
                        t.getNota(), t.getCreatedAt(), null))
                .toList();
    }

    /**
     * Lo pagado de cada gasto va a la lista en la fecha del pago; lo que falta, a «por pagar».
     * Un gasto en cero (como el transporte de un mes sin pasajes) no aparece en ninguno.
     */
    private List<Movimiento> gastosPagados(MesPresupuestal mes, LocalDate inicio,
                                           List<PorPagar> porPagar, Map<UUID, String> nombres) {
        List<Movimiento> resultado = new ArrayList<>();
        for (Gasto g : gastos.listarDelMes(mes.getId())) {
            boolean fijo = g.getPlantillaId() != null || g.getOrigen() == OrigenGasto.PLANTILLA;
            BigDecimal pendiente = g.saldoPendiente();
            if (pendiente.signum() > 0) {
                porPagar.add(new PorPagar(g.getId(), g.getNombre(), g.getCategoria().name(),
                        g.getMonto(), pendiente,
                        g.getDiaVencimiento() == null
                                ? null
                                : ServicioInicio.vencimientoEn(mes.periodo(),
                                        g.getDiaVencimiento()),
                        fijo));
            }
            if (g.getMontoPagado().signum() > 0) {
                resultado.add(new Movimiento(TipoMovimiento.GASTO, g.getId(),
                        g.getFechaPago() != null ? g.getFechaPago() : inicio, g.getNombre(),
                        g.getCategoria().name(), g.getMontoPagado().negate(), true,
                        fijo ? "FIJO" : null,
                        pendiente.signum() > 0 ? "Pagado en parte"
                                : nombreDe(g.getCuentaId(), nombres, null),
                        g.getNotas(), g.getCreatedAt(), g.getCuentaId()));
            }
        }
        return resultado;
    }

    /** Las compras del día a día. Las de crédito se ven, pero salen cuando vence el corte. */
    private List<Movimiento> comprasDelMes(UUID mesId, Map<UUID, String> nombres) {
        return compras.listarDelMes(mesId).stream()
                .map((Compra c) -> {
                    boolean credito = c.getMedio() == MedioPago.CREDITO;
                    String detalle = credito
                            ? (c.getTarjeta() == null ? "A crédito" : c.getTarjeta().getNombre())
                                    + " · se paga el " + ServicioInicio.diaYMes(c.vencimiento())
                            : nombreDe(c.getCuentaId(), nombres,
                                    c.getMedio() == MedioPago.DEBITO ? "Débito" : "Efectivo");
                    return new Movimiento(TipoMovimiento.COMPRA, c.getId(), c.getFecha(),
                            c.getDescripcion(), c.getCategoria().name(), c.getMonto().negate(),
                            !credito, credito ? "CREDITO" : null, detalle, c.getNota(),
                            c.getCreatedAt(), c.getCuentaId());
                })
                .toList();
    }

    private List<Movimiento> abonosDelMes(UUID mesId, Map<UUID, String> nombres) {
        return abonos.listarDelMes(mesId).stream()
                .map((AbonoDeuda a) -> a.getDeuda().isAFavor()
                        // Un cobro de lo que le deben: dinero que entra.
                        ? new Movimiento(TipoMovimiento.ABONO, a.getId(), a.getFecha(),
                                a.getDeuda().getAcreedor() + " te pagó", "COBRO", a.getMonto(),
                                true, null, nombreDe(a.getCuentaId(), nombres, "Te debía"),
                                a.getNota(), a.getCreatedAt(), a.getCuentaId())
                        : new Movimiento(TipoMovimiento.ABONO, a.getId(), a.getFecha(),
                                "Pago a " + a.getDeuda().getAcreedor(), "DEUDA",
                                a.getMonto().negate(), true, null,
                                nombreDe(a.getCuentaId(), nombres, null), a.getNota(),
                                a.getCreatedAt(), a.getCuentaId()))
                .toList();
    }

    /** Como en el resumen, las cuotas se cruzan con el mes calendario, no el presupuestal. */
    private List<Movimiento> cuotasPagadas(UUID usuarioId, YearMonth periodo,
                                           Map<UUID, String> nombres) {
        return cuotas.pagadasEntre(usuarioId, periodo.atDay(1), periodo.atEndOfMonth()).stream()
                .map((CuotaCredito q) -> new Movimiento(TipoMovimiento.CUOTA, q.getId(),
                        q.getFechaPago() != null ? q.getFechaPago() : q.getFecha(),
                        "Cuota " + q.getNumero() + " · " + q.getCredito().getEntidad(), "DEUDA",
                        (q.getMontoPagado() != null ? q.getMontoPagado() : q.getValorCuota())
                                .negate(),
                        true, null, "Crédito · cuota " + q.getNumero() + " de "
                                + q.getCredito().getPlazoCuotas()
                                + (q.getCuentaId() == null ? ""
                                        : " · " + nombreDe(q.getCuentaId(), nombres, "")),
                        null, null, q.getCuentaId()))
                .toList();
    }

    /**
     * Las cuotas de crédito que vencen en el mes (calendario, como en el resumen) y siguen sin
     * pagar. Van con los gastos por pagar para que se paguen desde el mismo sitio, eligiendo la
     * cuenta: un crédito se suele pagar desde la cuenta del mismo banco.
     */
    private List<PorPagar> cuotasPorPagar(UUID usuarioId, YearMonth periodo) {
        return cuotas.pendientesHasta(usuarioId, periodo.atEndOfMonth()).stream()
                .filter(q -> !q.getFecha().isBefore(periodo.atDay(1)))
                .map(q -> new PorPagar(q.getId(),
                        "Cuota " + q.getNumero() + " · " + q.getCredito().getEntidad(), "DEUDA",
                        q.getValorCuota(), q.getValorCuota(), q.getFecha(), false, "CUOTA"))
                .toList();
    }

    private List<Movimiento> movimientosDeAhorro(UUID mesId) {
        return ahorro.listarDelMes(mesId).stream()
                .map((MovimientoAhorro m) -> {
                    boolean aporte = m.getTipo() == TipoMovimientoAhorro.APORTE;
                    return new Movimiento(TipoMovimiento.AHORRO, m.getId(), m.getFecha(),
                            (aporte ? "Ahorro · " : "Retiro · ") + m.getMeta().getNombre(),
                            "AHORRO", aporte ? m.getMonto().negate() : m.getMonto(), true, null,
                            null, m.getNota(), m.getCreatedAt());
                })
                .toList();
    }

    /** Lo que se pagó este mes de compras a crédito de meses anteriores, por tarjeta. */
    private List<Movimiento> tarjetasPagadas(UUID usuarioId, YearMonth periodo) {
        Map<String, List<Compra>> porTarjeta = new LinkedHashMap<>();
        for (Compra c : compras.cortesDe(usuarioId, (short) periodo.getYear(),
                (short) periodo.getMonthValue())) {
            if (c.isPagado()) {
                String nombre = c.getTarjeta() == null ? "la tarjeta" : c.getTarjeta().getNombre();
                porTarjeta.computeIfAbsent(nombre, k -> new ArrayList<>()).add(c);
            }
        }
        List<Movimiento> resultado = new ArrayList<>();
        porTarjeta.forEach((nombre, lista) -> {
            BigDecimal total = lista.stream().map(Compra::getMonto)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            LocalDate fecha = lista.getFirst().vencimiento();
            resultado.add(new Movimiento(TipoMovimiento.TARJETA, null, fecha,
                    "Pago de " + nombre, "DEUDA", total.negate(), true, null,
                    lista.size() == 1 ? "1 compra" : lista.size() + " compras", null, null));
        });
        return resultado;
    }
}

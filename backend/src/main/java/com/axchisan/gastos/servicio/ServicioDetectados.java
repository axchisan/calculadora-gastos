package com.axchisan.gastos.servicio;

import com.axchisan.gastos.deteccion.AvisoBancario;
import com.axchisan.gastos.deteccion.ClaseMovimiento;
import com.axchisan.gastos.deteccion.LectorAvisosBancolombia;
import com.axchisan.gastos.deteccion.LectorExtractoBancolombia;
import com.axchisan.gastos.dominio.CategoriaGasto;
import com.axchisan.gastos.dominio.Deuda;
import com.axchisan.gastos.dominio.Ingreso;
import com.axchisan.gastos.dominio.MedioPago;
import com.axchisan.gastos.dominio.MesPresupuestal;
import com.axchisan.gastos.dominio.OrigenCompra;
import com.axchisan.gastos.dominio.TipoIngreso;
import com.axchisan.gastos.dominio.MovimientoDetectado;
import com.axchisan.gastos.dominio.MovimientoDetectado.Estado;
import com.axchisan.gastos.dominio.MovimientoDetectado.Origen;
import com.axchisan.gastos.dominio.ReglaDeteccion;
import com.axchisan.gastos.dominio.Usuario;
import com.axchisan.gastos.dominio.Cuenta;
import com.axchisan.gastos.dominio.TipoCuenta;
import com.axchisan.gastos.repositorio.CuentaRepository;
import com.axchisan.gastos.repositorio.MesPresupuestalRepository;
import com.axchisan.gastos.repositorio.MovimientoDetectadoRepository;
import com.axchisan.gastos.repositorio.ReglaDeteccionRepository;
import com.axchisan.gastos.repositorio.UsuarioRepository;
import com.axchisan.gastos.servicio.ServicioMovimientos.Movimiento;
import com.axchisan.gastos.servicio.ServicioMovimientos.TipoMovimiento;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * La bandeja de movimientos detectados: recibe avisos y extractos, los interpreta, quita lo
 * repetido y lo que ya estaba apuntado, aplica las reglas del usuario y deja el resto por revisar.
 *
 * <p>Nada de esto crea gastos ni ingresos: solo propone. Ver docs/REGISTRO-AUTOMATICO.md.
 */
@Service
public class ServicioDetectados {

    /** Días de diferencia que se toleran al cruzar: el extracto a veces fecha al día siguiente. */
    private static final int TOLERANCIA_DIAS = 1;

    private final MovimientoDetectadoRepository detectados;
    private final ReglaDeteccionRepository reglas;
    private final UsuarioRepository usuarios;
    private final MesPresupuestalRepository meses;
    private final ServicioMovimientos movimientos;
    private final ServicioCompras compras;
    private final ServicioGastos gastos;
    private final ServicioDeudas deudas;
    private final CuentaRepository cuentas;
    private final ServicioTraslados traslados;

    public ServicioDetectados(MovimientoDetectadoRepository detectados,
                              ReglaDeteccionRepository reglas, UsuarioRepository usuarios,
                              MesPresupuestalRepository meses, ServicioMovimientos movimientos,
                              ServicioCompras compras, ServicioGastos gastos,
                              ServicioDeudas deudas, CuentaRepository cuentas,
                              ServicioTraslados traslados) {
        this.traslados = traslados;
        this.detectados = detectados;
        this.reglas = reglas;
        this.usuarios = usuarios;
        this.meses = meses;
        this.movimientos = movimientos;
        this.compras = compras;
        this.gastos = gastos;
        this.deudas = deudas;
        this.cuentas = cuentas;
    }

    /**
     * Cómo registrar un movimiento detectado.
     *
     * @param categoria   de la compra o del gasto
     * @param tipoIngreso del ingreso
     * @param medio       de la compra; por defecto, débito (salió de la cuenta)
     * @param deudaId     la deuda a la que se abona, o de la que se cobra
     * @param mesId       por defecto, el mes presupuestal de la fecha del movimiento
     * @param siempre     crear una regla para que lo siguiente de esa contraparte llegue igual
     * @param gastoId     el gasto del mes que se paga ({@code PAGO}); si falta, el sugerido
     * @param cuentaId    la otra cuenta propia de un traslado; si falta, la sugerida
     */
    public record Aceptacion(ReglaDeteccion.Destino destino, String descripcion,
                             CategoriaGasto categoria, TipoIngreso tipoIngreso, MedioPago medio,
                             UUID deudaId, UUID mesId, boolean siempre, UUID gastoId,
                             UUID cuentaId) {

        public Aceptacion(ReglaDeteccion.Destino destino, String descripcion,
                          CategoriaGasto categoria, TipoIngreso tipoIngreso, MedioPago medio,
                          UUID deudaId, UUID mesId, boolean siempre) {
            this(destino, descripcion, categoria, tipoIngreso, medio, deudaId, mesId, siempre,
                    null, null);
        }
    }

    public enum Resultado { NUEVO, REPETIDO, IGNORADO }

    public record AvisoRecibido(Resultado resultado, MovimientoDetectado detectado) {
    }

    /**
     * @param leidos      líneas de movimientos encontradas en el PDF
     * @param yaEstaban   las que ya se habían importado antes (el mismo PDF o uno que se solapa)
     * @param pendientes  las que quedaron por revisar
     */
    public record ResumenImportacion(String cuenta, LocalDate desde, LocalDate hasta, int leidos,
                                     int yaEstaban, int pendientes, int duplicados,
                                     int yaRegistrados, int descartados, int anteriores) {
    }

    /** Días antes del inicio del mes en curso que se importan si no hay cuentas anotadas. */
    private static final int DIAS_ANTES_DEL_MES = 7;

    /**
     * Desde qué día se importa un extracto: el último día en que se anotó el saldo del banco
     * principal, porque hasta ahí todo quedó cuadrado a mano (con otras convenciones, como lo
     * que manda la familia en un solo ingreso neto) y traerlo llenaría la bandeja de ruido. Ese
     * mismo día sí se importa: lo que ya estaba apuntado se reconoce solo. Sin cuentas anotadas,
     * desde el inicio del mes presupuestal en curso con una semana de margen.
     */
    public LocalDate importarDesde(UUID usuarioId, LocalDate hoy) {
        return cuentas.listarDelUsuario(usuarioId).stream()
                .filter(Cuenta::isActiva)
                .filter(c -> c.getTipo() == TipoCuenta.BANCO)
                .min(Comparator.comparingInt(Cuenta::getOrden))
                .map(Cuenta::getSaldoAl)
                .orElseGet(() -> ServicioInicio.vencimientoEn(ServicioInicio.periodoDe(hoy), 28)
                        .minusDays(DIAS_ANTES_DEL_MES));
    }

    // --- entrada ---

    @Transactional
    public AvisoRecibido recibirAviso(UUID usuarioId, Origen origen, String texto) {
        if (origen == Origen.PDF) {
            throw new IllegalArgumentException("Los extractos se importan aparte");
        }
        if (LectorAvisosBancolombia.noEsMovimiento(texto)) {
            return new AvisoRecibido(Resultado.IGNORADO, null);
        }
        String limpio = texto.replaceAll("\\s+", " ").trim();
        String huella = huella(origen.name(), limpio);
        if (detectados.existeHuella(usuarioId, huella)) {
            return new AvisoRecibido(Resultado.REPETIDO, null);
        }
        Usuario usuario = usuario(usuarioId);
        Optional<AvisoBancario> aviso = LectorAvisosBancolombia.leer(limpio);
        MovimientoDetectado d = aviso
                .map(a -> new MovimientoDetectado(usuario, origen, a, limpio, huella))
                .orElseGet(() -> MovimientoDetectado.noReconocido(usuario, origen,
                        LectorAvisosBancolombia.BANCO, limpio, huella));
        if (aviso.isPresent()) {
            procesar(usuarioId, d, new Contexto(usuarioId));
        }
        return new AvisoRecibido(Resultado.NUEVO, detectados.save(d));
    }

    @Transactional
    public ResumenImportacion importarExtracto(UUID usuarioId, byte[] pdf, LocalDate hoy) {
        return importar(usuarioId, LectorExtractoBancolombia.leer(pdf),
                importarDesde(usuarioId, hoy));
    }

    @Transactional
    public ResumenImportacion importar(UUID usuarioId, LectorExtractoBancolombia.Extracto extracto,
                                       LocalDate importarDesde) {
        if (extracto.lineas().isEmpty()) {
            throw new IllegalArgumentException(
                    "No se encontró ningún movimiento: ¿es el PDF «Movimientos» de Bancolombia?");
        }
        Usuario usuario = usuario(usuarioId);
        reglaDeCuentasPropias(usuario, extracto.titular());
        Contexto contexto = new Contexto(usuarioId);
        // Dos compras iguales el mismo día son dos líneas idénticas: el número de aparición
        // las distingue, y como el extracto es siempre el mismo, la huella se repite al
        // importar otra vez un PDF que se solapa.
        Map<String, Integer> apariciones = new HashMap<>();
        int yaEstaban = 0;
        int pendientes = 0;
        int duplicados = 0;
        int yaRegistrados = 0;
        int descartados = 0;
        int anteriores = 0;
        LocalDate desde = null;
        LocalDate hasta = null;
        // Del más viejo al más reciente, para que los cruces sigan el orden en que ocurrieron.
        List<LectorExtractoBancolombia.Linea> lineas = extracto.lineas().reversed();
        for (LectorExtractoBancolombia.Linea linea : lineas) {
            AvisoBancario a = linea.aviso();
            if (a.fecha().isBefore(importarDesde)) {
                anteriores++;
                continue;
            }
            desde = desde == null || a.fecha().isBefore(desde) ? a.fecha() : desde;
            hasta = hasta == null || a.fecha().isAfter(hasta) ? a.fecha() : hasta;
            String clave = a.fecha() + "|" + (a.entra() ? "+" : "-") + a.monto() + "|"
                    + linea.descripcion();
            int n = apariciones.merge(clave, 1, Integer::sum);
            String huella = huella(Origen.PDF.name(), extracto.cuenta() + "|" + clave + "|" + n);
            if (detectados.existeHuella(usuarioId, huella)) {
                yaEstaban++;
                continue;
            }
            String texto = a.fecha() + " " + linea.descripcion() + " "
                    + (a.entra() ? "" : "-") + "$ " + a.monto().toPlainString();
            MovimientoDetectado d = new MovimientoDetectado(usuario, Origen.PDF, a, texto, huella);
            procesar(usuarioId, d, contexto);
            detectados.save(d);
            // Se guarda al momento para que la siguiente línea pueda cruzarse con esta.
            detectados.flush();
            switch (d.getEstado()) {
                case PENDIENTE -> pendientes++;
                case DUPLICADO -> duplicados++;
                case YA_REGISTRADO -> yaRegistrados++;
                case DESCARTADO -> descartados++;
                default -> {
                }
            }
        }
        return new ResumenImportacion(extracto.cuenta(), desde, hasta, lineas.size(), yaEstaban,
                pendientes, duplicados, yaRegistrados, descartados, anteriores);
    }

    /**
     * Las transferencias entre cuentas del mismo titular (de Bancolombia a su Nequi, a su Nu)
     * no son ni gasto ni ingreso. El extracto trae el nombre completo del titular; con él se
     * crea, una sola vez, una regla que las propone como traslado. Se compara con las tres primeras palabras,
     * la tercera recortada (seis letras como mucho, y nunca entera), porque el banco trunca
     * los nombres de cuentas según el espacio que tiene.
     */
    private void reglaDeCuentasPropias(Usuario usuario, String titular) {
        if (titular == null) {
            return;
        }
        String[] palabras = titular.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
        if (palabras.length < 3) {
            return;
        }
        String valor = palabras[0] + " " + palabras[1] + " "
                + palabras[2].substring(0,
                        Math.min(6, Math.max(3, palabras[2].length() - 1)));
        boolean existe = reglas.listarDelUsuario(usuario.getId()).stream()
                .anyMatch(r -> r.getCampo() == ReglaDeteccion.Campo.CONTRAPARTE
                        && r.getValor().equalsIgnoreCase(valor));
        if (!existe) {
            // Antes se descartaban; ahora se proponen como traslado para que el saldo de cada
            // cuenta siga a la plata.
            reglas.saveAndFlush(new ReglaDeteccion(usuario, ReglaDeteccion.Campo.CONTRAPARTE,
                    valor, ReglaDeteccion.Accion.SUGERIR, ReglaDeteccion.Destino.TRASLADO, null,
                    "Entre tus cuentas"));
        }
    }

    // --- la bandeja ---

    /**
     * La bandeja. Lo pendiente que no viene de una regla del usuario vuelve a recibir la
     * sugerencia de ahora: un gasto añadido después de que llegara el aviso, o una cuenta de
     * efectivo recién creada, cambian lo que tiene sentido proponer.
     */
    @Transactional
    public List<MovimientoDetectado> listar(UUID usuarioId, Collection<Estado> estados) {
        List<MovimientoDetectado> lista = detectados.listar(usuarioId,
                estados == null || estados.isEmpty() ? List.of(Estado.PENDIENTE) : estados);
        Contexto contexto = null;
        for (MovimientoDetectado d : lista) {
            if (d.getEstado() == Estado.PENDIENTE && d.getReglaId() == null
                    && d.getClase() != null && d.getMonto() != null) {
                if (contexto == null) {
                    contexto = new Contexto(usuarioId);
                }
                sugerirPorDefecto(d, contexto, false);
            }
        }
        return lista;
    }

    @Transactional
    public MovimientoDetectado descartar(UUID usuarioId, UUID id, String motivo) {
        return descartar(usuarioId, id, motivo, false);
    }

    /** Con {@code siempre}, lo siguiente de esa contraparte se descarta solo. */
    @Transactional
    public MovimientoDetectado descartar(UUID usuarioId, UUID id, String motivo,
                                         boolean siempre) {
        MovimientoDetectado d = buscar(usuarioId, id);
        d.descartar(motivo == null || motivo.isBlank() ? "Descartado a mano" : motivo);
        if (siempre) {
            recordar(usuarioId, d, ReglaDeteccion.Accion.DESCARTAR, null, null,
                    "Se descarta siempre", null);
        }
        return d;
    }

    @Transactional
    public MovimientoDetectado marcarYaRegistrado(UUID usuarioId, UUID id) {
        MovimientoDetectado d = buscar(usuarioId, id);
        d.marcarYaRegistrado(null, null, "Marcado a mano como ya registrado");
        return d;
    }

    @Transactional
    public MovimientoDetectado reabrir(UUID usuarioId, UUID id) {
        MovimientoDetectado d = buscar(usuarioId, id);
        try {
            d.reabrir();
        } catch (IllegalStateException e) {
            throw new IllegalArgumentException(e.getMessage());
        }
        return d;
    }

    /** Lo registra en la app (compra, gasto pagado, ingreso o abono) y lo saca de la bandeja. */
    @Transactional
    public MovimientoDetectado aceptar(UUID usuarioId, UUID id, Aceptacion a) {
        MovimientoDetectado d = buscar(usuarioId, id);
        if (d.getEstado() != Estado.PENDIENTE) {
            throw new IllegalArgumentException("Solo se puede registrar algo que esté por revisar");
        }
        if (a.destino() == null) {
            throw new IllegalArgumentException("Falta decir cómo se registra");
        }
        boolean entra = Boolean.TRUE.equals(d.getEntra());
        String descripcion = a.descripcion() == null || a.descripcion().isBlank()
                ? (d.getContraparte() == null ? "Movimiento" : d.getContraparte())
                : a.descripcion().trim();
        UUID mesId = a.mesId() != null ? a.mesId() : mesDe(usuarioId, d.getFecha());
        // La cuenta del banco que avisó: ahí entró o de ahí salió la plata.
        UUID banco = cuentaDelBanco(usuarioId, d.getBanco()).map(Cuenta::getId).orElse(null);
        String tipo;
        UUID creado;
        String categoriaRegla;
        UUID objetivoRegla = a.deudaId();
        switch (a.destino()) {
            case COMPRA -> {
                exigirQueSale(entra);
                CategoriaGasto categoria = a.categoria() == null ? CategoriaGasto.OTRO
                        : a.categoria();
                MedioPago medio = a.medio() == null ? MedioPago.DEBITO : a.medio();
                if (medio == MedioPago.CREDITO) {
                    throw new IllegalArgumentException(
                            "Lo que avisa el banco salió de la cuenta: no puede ser a crédito");
                }
                UUID cuenta = medio == MedioPago.EFECTIVO
                        ? CambiosDeCuentas.efectivo(cuentas.listarDelUsuario(usuarioId))
                                .map(Cuenta::getId).orElse(null)
                        : banco;
                creado = compras.registrar(usuarioId, null, mesId, d.getFecha(), descripcion,
                        categoria, d.getMonto(), medio, null, null, OrigenCompra.NOTIFICACION,
                        cuenta).getId();
                tipo = "COMPRA";
                categoriaRegla = categoria.name();
            }
            case GASTO -> {
                exigirQueSale(entra);
                CategoriaGasto categoria = a.categoria() == null ? CategoriaGasto.OTRO
                        : a.categoria();
                var gasto = gastos.crear(usuarioId, mesId, descripcion, categoria, d.getMonto(),
                        null, null);
                gastos.marcarPagado(usuarioId, gasto.getId(), d.getFecha(), banco);
                creado = gasto.getId();
                tipo = "GASTO";
                categoriaRegla = categoria.name();
            }
            case PAGO -> {
                exigirQueSale(entra);
                UUID gastoId = a.gastoId() != null ? a.gastoId()
                        : d.getSugerenciaDestino() == ReglaDeteccion.Destino.PAGO
                                ? d.getSugerenciaObjetivo() : null;
                if (gastoId == null) {
                    throw new IllegalArgumentException("Falta elegir qué gasto se pagó");
                }
                var gasto = gastos.pagarCon(usuarioId, gastoId, d.getMonto(), d.getFecha(),
                        banco);
                creado = gasto.getId();
                tipo = "GASTO";
                descripcion = gasto.getNombre();
                categoriaRegla = gasto.getCategoria().name();
                // Cada mes el gasto es otro: la regla lo recuerda por el nombre.
                objetivoRegla = null;
            }
            case TRASLADO -> {
                UUID otra = a.cuentaId() != null ? a.cuentaId()
                        : d.getSugerenciaDestino() == ReglaDeteccion.Destino.TRASLADO
                                ? d.getSugerenciaObjetivo() : null;
                if (otra == null) {
                    throw new IllegalArgumentException("Falta elegir la otra cuenta");
                }
                if (banco == null) {
                    throw new IllegalArgumentException(
                            "Anota primero tu cuenta de " + d.getBanco() + " en Mis cuentas");
                }
                var t = entra
                        ? traslados.crear(usuarioId, null, otra, banco, d.getMonto(),
                                d.getFecha(), null)
                        : traslados.crear(usuarioId, null, banco, otra, d.getMonto(),
                                d.getFecha(), null);
                creado = t.getId();
                tipo = "TRASLADO";
                descripcion = t.getOrigen().getNombre() + " → " + t.getDestino().getNombre();
                categoriaRegla = null;
                objetivoRegla = otra;
            }
            case INGRESO -> {
                if (!entra) {
                    throw new IllegalArgumentException("Esa plata salió: no puede ser un ingreso");
                }
                TipoIngreso tipoIngreso = a.tipoIngreso() == null ? TipoIngreso.OTRO
                        : a.tipoIngreso();
                MesPresupuestal mes = meses.buscarDelUsuario(usuarioId, mesId)
                        .orElseThrow(() -> new RecursoNoEncontrado("el mes", mesId));
                if (mes.isCerrado()) {
                    throw new ServicioMeses.MesCerrado(mes.periodo());
                }
                Ingreso ingreso = new Ingreso(descripcion, d.getMonto(), d.getFecha(), true);
                ingreso.setTipo(tipoIngreso);
                mes.agregarIngreso(ingreso);
                meses.saveAndFlush(mes);
                creado = ingreso.getId();
                tipo = "INGRESO";
                categoriaRegla = tipoIngreso.name();
            }
            case ABONO -> {
                if (a.deudaId() == null) {
                    throw new IllegalArgumentException("Falta elegir la deuda");
                }
                Deuda deuda = deudas.buscar(usuarioId, a.deudaId());
                if (deuda.isAFavor() != entra) {
                    throw new IllegalArgumentException(deuda.isAFavor()
                            ? "Un cobro de lo que te deben tiene que ser plata que entra"
                            : "Un abono a una deuda tiene que ser plata que sale");
                }
                creado = deudas.registrarAbono(usuarioId, deuda.getId(), d.getMonto(),
                        d.getFecha(), mesId, null, banco).getId();
                tipo = "ABONO";
                categoriaRegla = null;
                descripcion = (deuda.isAFavor() ? "Cobro a " : "Abono a ")
                        + deuda.getAcreedor();
            }
            default -> throw new IllegalArgumentException("Destino desconocido");
        }
        d.aceptar(tipo, creado, descripcion);
        if (a.siempre()) {
            boolean sinNombre = a.destino() == ReglaDeteccion.Destino.ABONO
                    || a.destino() == ReglaDeteccion.Destino.TRASLADO;
            recordar(usuarioId, d, ReglaDeteccion.Accion.SUGERIR, a.destino(), categoriaRegla,
                    sinNombre ? null : descripcion, objetivoRegla);
        }
        return d;
    }

    /**
     * La cuenta propia del banco que avisó: la que lleva su nombre («Bancolombia») o, si ninguna,
     * la cuenta principal.
     */
    @Transactional(readOnly = true)
    public Optional<Cuenta> cuentaDelBanco(UUID usuarioId, String banco) {
        List<Cuenta> todas = cuentas.listarDelUsuario(usuarioId);
        if (banco != null && !banco.isBlank()) {
            String buscado = ReglaDeteccion.normalizar(banco);
            Optional<Cuenta> conNombre = todas.stream().filter(Cuenta::isActiva)
                    .filter(c -> ReglaDeteccion.normalizar(c.getNombre()).contains(buscado))
                    .findFirst();
            if (conNombre.isPresent()) {
                return conNombre;
            }
        }
        return CambiosDeCuentas.principal(todas);
    }

    /**
     * Los gastos del mes del movimiento que tienen algo por pagar, con los del mismo valor
     * primero: son los candidatos para «Pagar un gasto fijo».
     */
    @Transactional(readOnly = true)
    public List<ServicioMovimientos.PorPagar> porPagarPara(UUID usuarioId, UUID id) {
        MovimientoDetectado d = buscar(usuarioId, id);
        YearMonth periodo = ServicioInicio.periodoDe(d.getFecha());
        return meses.buscarPorPeriodo(usuarioId, (short) periodo.getYear(),
                        (short) periodo.getMonthValue())
                .map(m -> movimientos.del(usuarioId, m.getId()).porPagar())
                .orElse(List.of())
                .stream()
                .sorted(Comparator.comparing(
                        (ServicioMovimientos.PorPagar p) -> d.getMonto() == null
                                || p.pendiente().compareTo(d.getMonto()) != 0))
                .toList();
    }

    private static void exigirQueSale(boolean entra) {
        if (entra) {
            throw new IllegalArgumentException("Esa plata entró: regístrala como ingreso");
        }
    }

    private UUID mesDe(UUID usuarioId, LocalDate fecha) {
        YearMonth periodo = ServicioInicio.periodoDe(fecha);
        return meses.buscarPorPeriodo(usuarioId, (short) periodo.getYear(),
                        (short) periodo.getMonthValue())
                .map(MesPresupuestal::getId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Todavía no existe el mes de " + periodo + ": créalo primero"));
    }

    /**
     * «Hacerlo siempre así»: una regla por la referencia (cuenta, llave o celular), que es lo más
     * preciso, o por la contraparte si no hay referencia. Reemplaza la que hubiera para lo mismo.
     */
    private void recordar(UUID usuarioId, MovimientoDetectado d, ReglaDeteccion.Accion accion,
                          ReglaDeteccion.Destino destino, String categoria, String nombre,
                          UUID objetivo) {
        boolean porReferencia = d.getReferencia() != null && !d.getReferencia().isBlank();
        String valor = porReferencia ? d.getReferencia() : d.getContraparte();
        if (valor == null || valor.isBlank()) {
            return;
        }
        ReglaDeteccion.Campo campo = porReferencia ? ReglaDeteccion.Campo.REFERENCIA
                : ReglaDeteccion.Campo.CONTRAPARTE;
        reglas.listarDelUsuario(usuarioId).stream()
                .filter(r -> r.getCampo() == campo && r.getValor().equalsIgnoreCase(valor.trim()))
                .forEach(reglas::delete);
        reglas.flush();
        ReglaDeteccion regla = new ReglaDeteccion(usuario(usuarioId), campo, valor, accion,
                destino, categoria, nombre);
        regla.setObjetivoId(objetivo);
        reglas.save(regla);
        for (MovimientoDetectado otro : detectados.listar(usuarioId, List.of(Estado.PENDIENTE))) {
            if (regla.aplica(otro.getReferencia(), otro.getContraparte(),
                    Boolean.TRUE.equals(otro.getEntra()))) {
                otro.aplicarRegla(regla);
            }
        }
    }

    // --- reglas ---

    @Transactional(readOnly = true)
    public List<ReglaDeteccion> reglas(UUID usuarioId) {
        return reglas.listarDelUsuario(usuarioId);
    }

    /** Crea la regla y la aplica a lo que esté pendiente. */
    @Transactional
    public ReglaDeteccion crearRegla(UUID usuarioId, ReglaDeteccion.Campo campo, String valor,
                                     ReglaDeteccion.Accion accion, ReglaDeteccion.Destino destino,
                                     String categoria, String nombre, UUID objetivoId) {
        ReglaDeteccion nueva = new ReglaDeteccion(usuario(usuarioId), campo, valor, accion,
                destino, categoria, nombre);
        nueva.setObjetivoId(objetivoId);
        ReglaDeteccion regla = reglas.save(nueva);
        for (MovimientoDetectado d : detectados.listar(usuarioId, List.of(Estado.PENDIENTE))) {
            if (regla.aplica(d.getReferencia(), d.getContraparte(),
                    Boolean.TRUE.equals(d.getEntra()))) {
                d.aplicarRegla(regla);
            }
        }
        return regla;
    }

    @Transactional
    public void eliminarRegla(UUID usuarioId, UUID reglaId) {
        ReglaDeteccion regla = reglas.buscarDelUsuario(usuarioId, reglaId)
                .orElseThrow(() -> new RecursoNoEncontrado("la regla", reglaId));
        reglas.delete(regla);
    }

    // --- el proceso ---

    /** Lo que se reutiliza mientras se procesa un lote: reglas y movimientos de cada mes. */
    private final class Contexto {
        private final UUID usuarioId;
        private final List<ReglaDeteccion> reglasDelUsuario;
        private final Map<YearMonth, Optional<ServicioMovimientos.MovimientosDelMes>> delMes =
                new HashMap<>();
        private final Set<UUID> reclamados;
        /** Gastos ya propuestos como pago de otro aviso de este lote. */
        private final Set<UUID> gastosPropuestos = new HashSet<>();
        private List<Cuenta> cuentasDelUsuario;

        Contexto(UUID usuarioId) {
            this.usuarioId = usuarioId;
            this.reglasDelUsuario = reglas.listarDelUsuario(usuarioId);
            this.reclamados = new HashSet<>(detectados.registradosReclamados(usuarioId));
        }

        private Optional<ServicioMovimientos.MovimientosDelMes> mes(YearMonth periodo) {
            return delMes.computeIfAbsent(periodo, p -> meses
                    .buscarPorPeriodo(usuarioId, (short) p.getYear(), (short) p.getMonthValue())
                    .map(MesPresupuestal::getId)
                    .map(mesId -> movimientos.del(usuarioId, mesId)));
        }

        List<Movimiento> registradosEn(YearMonth periodo) {
            return mes(periodo).map(ServicioMovimientos.MovimientosDelMes::movimientos)
                    .orElse(List.of());
        }

        List<ServicioMovimientos.PorPagar> porPagarEn(YearMonth periodo) {
            return mes(periodo).map(ServicioMovimientos.MovimientosDelMes::porPagar)
                    .orElse(List.of());
        }

        List<Cuenta> cuentas() {
            if (cuentasDelUsuario == null) {
                cuentasDelUsuario = cuentas.listarDelUsuario(usuarioId);
            }
            return cuentasDelUsuario;
        }
    }

    private void procesar(UUID usuarioId, MovimientoDetectado d, Contexto contexto) {
        Optional<MovimientoDetectado> original = mismoPorOtroCanal(usuarioId, d);
        if (original.isPresent()) {
            d.marcarDuplicado(original.get());
            return;
        }
        if (d.getClase() == ClaseMovimiento.INTERESES) {
            d.descartar("Intereses de la cuenta");
            return;
        }
        for (ReglaDeteccion regla : contexto.reglasDelUsuario) {
            if (regla.aplica(d.getReferencia(), d.getContraparte(),
                    Boolean.TRUE.equals(d.getEntra()))) {
                d.aplicarRegla(regla);
                if (regla.getAccion() == ReglaDeteccion.Accion.DESCARTAR) {
                    return;
                }
                break;
            }
        }
        Optional<Movimiento> registrado = yaRegistrado(d, contexto);
        if (registrado.isPresent()) {
            Movimiento m = registrado.get();
            if (m.tipo() != TipoMovimiento.SUELDO) {
                contexto.reclamados.add(m.id());
            }
            d.marcarYaRegistrado(m.tipo().name(), m.id(), "Ya está: " + m.titulo());
            return;
        }
        if (d.getSugerenciaDestino() == ReglaDeteccion.Destino.PAGO
                && d.getSugerenciaObjetivo() == null) {
            // La regla recuerda el gasto por su nombre: se busca el de este mes.
            gastoPendiente(d, contexto, p -> p.nombre().equalsIgnoreCase(
                    d.getSugerenciaNombre() == null ? "" : d.getSugerenciaNombre()))
                    .ifPresent(p -> d.sugerir(ReglaDeteccion.Destino.PAGO, p.categoria(),
                            p.nombre(), p.id()));
            return;
        }
        if (d.getSugerenciaDestino() != null) {
            return;
        }
        sugerirPorDefecto(d, contexto, true);
    }

    /**
     * Lo que se propone cuando ninguna regla dice nada: traslado para retiros y consignaciones,
     * el pago de un gasto del mes si sale justo lo que le falta, y si no, según la clase.
     *
     * @param puedeDescartar si un retiro sin cuenta de efectivo se descarta (al llegar) o se
     *                       deja como está (al refrescar la bandeja)
     */
    private void sugerirPorDefecto(MovimientoDetectado d, Contexto contexto,
                                   boolean puedeDescartar) {
        Optional<UUID> efectivo = CambiosDeCuentas.efectivo(contexto.cuentas())
                .map(Cuenta::getId);
        if (d.getClase() == ClaseMovimiento.RETIRO || esConsignacion(d)) {
            // Sacar del cajero o consignar mueve plata entre la cuenta y el efectivo: no es
            // gasto ni ingreso. Sin cuenta de efectivo no hay a dónde llevarla.
            if (efectivo.isPresent()) {
                d.sugerir(ReglaDeteccion.Destino.TRASLADO, null, null, efectivo.get());
            } else if (d.getClase() == ClaseMovimiento.RETIRO) {
                if (puedeDescartar) {
                    d.descartar("Retiro de cajero: el efectivo sigue siendo tuyo");
                }
            } else {
                d.sugerir(ReglaDeteccion.Destino.INGRESO, null, null);
            }
            return;
        }
        if (!Boolean.TRUE.equals(d.getEntra())) {
            // Lo que sale por lo mismo que falta pagar de un gasto del mes es, casi seguro, ese
            // pago: la cuota de una suscripción compartida, el arriendo.
            Optional<ServicioMovimientos.PorPagar> gasto = gastoPendiente(d, contexto,
                    p -> p.pendiente().compareTo(d.getMonto()) == 0);
            if (gasto.isPresent()) {
                ServicioMovimientos.PorPagar p = gasto.get();
                contexto.gastosPropuestos.add(p.id());
                d.sugerir(ReglaDeteccion.Destino.PAGO, p.categoria(), p.nombre(), p.id());
                return;
            }
        }
        d.sugerir(destinoPorDefecto(d.getClase()), null, null);
    }

    /** Un gasto con algo por pagar en el mes del movimiento que cumpla la condición. */
    private Optional<ServicioMovimientos.PorPagar> gastoPendiente(
            MovimientoDetectado d, Contexto contexto,
            java.util.function.Predicate<ServicioMovimientos.PorPagar> condicion) {
        return contexto.porPagarEn(ServicioInicio.periodoDe(d.getFecha())).stream()
                .filter(p -> !contexto.gastosPropuestos.contains(p.id()))
                .filter(condicion)
                .findFirst();
    }

    /** «Recibiste una consignación … desde corresponsal»: casi siempre efectivo propio. */
    private static boolean esConsignacion(MovimientoDetectado d) {
        if (d.getClase() != ClaseMovimiento.TRANSFERENCIA_RECIBIDA) {
            return false;
        }
        String contra = d.getContraparte() == null ? ""
                : ReglaDeteccion.normalizar(d.getContraparte());
        String texto = d.getTexto() == null ? "" : ReglaDeteccion.normalizar(d.getTexto());
        return contra.equals("corresponsal") || contra.equals("cajero")
                || contra.equals("oficina") || texto.contains("consignacion");
    }

    /**
     * El mismo movimiento que ya llegó por otro canal: mismo banco, signo e importe exacto, a un
     * día como mucho. Cada original solo se empareja con un aviso de cada canal, para que dos
     * compras iguales el mismo día no se coman una a la otra.
     */
    private Optional<MovimientoDetectado> mismoPorOtroCanal(UUID usuarioId, MovimientoDetectado d) {
        List<MovimientoDetectado> parecidos = detectados.parecidos(usuarioId, d.getBanco(),
                d.getMonto(), d.getEntra(), d.getFecha().minusDays(TOLERANCIA_DIAS),
                d.getFecha().plusDays(TOLERANCIA_DIAS));
        Set<UUID> yaEmparejados = new HashSet<>();
        for (MovimientoDetectado p : parecidos) {
            if (p.getOrigen() == d.getOrigen() && p.getDuplicadoDe() != null) {
                yaEmparejados.add(p.getDuplicadoDe());
            }
        }
        return parecidos.stream()
                .filter(p -> !p.getId().equals(d.getId()))
                .filter(p -> p.getEstado() != Estado.DUPLICADO)
                .filter(p -> p.getOrigen() != d.getOrigen())
                .filter(p -> !yaEmparejados.contains(p.getId()))
                .min(Comparator.comparingLong(p -> distancia(p.getFecha(), d.getFecha())));
    }

    /** Lo ya apuntado en la app con el mismo importe y signo, a un día como mucho. */
    private Optional<Movimiento> yaRegistrado(MovimientoDetectado d, Contexto contexto) {
        Set<YearMonth> periodos = new HashSet<>();
        for (int i = -TOLERANCIA_DIAS; i <= TOLERANCIA_DIAS; i++) {
            periodos.add(ServicioInicio.periodoDe(d.getFecha().plusDays(i)));
        }
        return periodos.stream()
                .flatMap(p -> contexto.registradosEn(p).stream())
                // Un traslado no tiene signo: es salida para una cuenta y entrada para la otra.
                .filter(m -> m.monto() != null && (m.tipo() == TipoMovimiento.TRASLADO
                        ? m.monto().compareTo(d.getMonto()) == 0
                        : m.monto().compareTo(d.montoConSigno()) == 0))
                .filter(m -> m.fecha() != null
                        && distancia(m.fecha(), d.getFecha()) <= TOLERANCIA_DIAS)
                .filter(m -> m.tipo() == TipoMovimiento.SUELDO
                        || !contexto.reclamados.contains(m.id()))
                .min(Comparator.comparingLong(m -> distancia(m.fecha(), d.getFecha())));
    }

    private static ReglaDeteccion.Destino destinoPorDefecto(ClaseMovimiento clase) {
        return switch (clase) {
            case COMPRA, PAGO_QR -> ReglaDeteccion.Destino.COMPRA;
            case TRANSFERENCIA_RECIBIDA, NOMINA, INTERESES -> ReglaDeteccion.Destino.INGRESO;
            default -> ReglaDeteccion.Destino.GASTO;
        };
    }

    private static long distancia(LocalDate a, LocalDate b) {
        return Math.abs(ChronoUnit.DAYS.between(a, b));
    }

    private MovimientoDetectado buscar(UUID usuarioId, UUID id) {
        return detectados.buscarDelUsuario(usuarioId, id)
                .orElseThrow(() -> new RecursoNoEncontrado("el movimiento detectado", id));
    }

    private Usuario usuario(UUID usuarioId) {
        return usuarios.findById(usuarioId)
                .orElseThrow(() -> new RecursoNoEncontrado("el usuario", usuarioId));
    }

    static String huella(String origen, String contenido) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest((origen + "|" + contenido).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

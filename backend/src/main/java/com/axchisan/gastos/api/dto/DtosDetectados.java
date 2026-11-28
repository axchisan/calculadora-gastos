package com.axchisan.gastos.api.dto;

import com.axchisan.gastos.deteccion.ClaseMovimiento;
import com.axchisan.gastos.dominio.MovimientoDetectado;
import com.axchisan.gastos.dominio.ReglaDeteccion;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Datos de entrada y salida de la bandeja de movimientos detectados. */
public final class DtosDetectados {

    private DtosDetectados() {
    }

    /**
     * @param monto       con signo: positivo si entra, negativo si sale
     * @param motivo      por qué se resolvió solo: «Ya llegó por sms», «Ya está: Mercado»…
     * @param cuentaId    la cuenta propia del banco que avisó (si el usuario la tiene anotada)
     */
    public record DetectadoDto(UUID id, MovimientoDetectado.Origen origen, String banco,
                               ClaseMovimiento clase, BigDecimal monto, LocalDate fecha,
                               LocalTime hora, String cuenta, String contraparte,
                               String referencia, MovimientoDetectado.Estado estado,
                               String motivo, UUID duplicadoDe, String coincideTipo,
                               UUID coincideId, ReglaDeteccion.Destino sugerenciaDestino,
                               String sugerenciaCategoria, String sugerenciaNombre,
                               UUID sugerenciaObjetivo, String texto, OffsetDateTime creado,
                               UUID cuentaId, String cuentaNombre) {

        public static DetectadoDto de(MovimientoDetectado d) {
            return de(d, null);
        }

        public static DetectadoDto de(MovimientoDetectado d, com.axchisan.gastos.dominio.Cuenta c) {
            return new DetectadoDto(d.getId(), d.getOrigen(), d.getBanco(), d.getClase(),
                    d.montoConSigno(), d.getFecha(), d.getHora(), d.getCuenta(),
                    d.getContraparte(), d.getReferencia(), d.getEstado(), d.getMotivo(),
                    d.getDuplicadoDe(), d.getCoincideTipo(), d.getCoincideId(),
                    d.getSugerenciaDestino(), d.getSugerenciaCategoria(),
                    d.getSugerenciaNombre(), d.getSugerenciaObjetivo(), d.getTexto(),
                    d.getCreatedAt(), c == null ? null : c.getId(),
                    c == null ? null : c.getNombre());
        }
    }

    public record AvisoRequest(
            @NotNull MovimientoDetectado.Origen origen,
            @NotBlank @Size(max = 4000) String texto) {
    }

    public record AvisoResponse(String resultado, DetectadoDto detectado) {
    }

    /** El PDF va en base64 dentro del JSON: Lambda y CloudFront tratan mal los binarios. */
    /** @param hoy solo para pruebas: el día desde el que se calcula qué es «el mes en curso» */
    public record ExtractoRequest(@NotBlank @Size(max = 8_000_000) String pdf, LocalDate hoy) {
    }

    /** @param siempre descartar solo lo siguiente de esa misma contraparte */
    public record DescartarRequest(@Size(max = 200) String motivo, Boolean siempre) {
    }

    public record ReglaDto(UUID id, ReglaDeteccion.Campo campo, String valor,
                           ReglaDeteccion.Accion accion, ReglaDeteccion.Destino destino,
                           String categoria, String nombre, UUID objetivoId) {

        public static ReglaDto de(ReglaDeteccion r) {
            return new ReglaDto(r.getId(), r.getCampo(), r.getValor(), r.getAccion(),
                    r.getDestino(), r.getCategoria(), r.getNombre(), r.getObjetivoId());
        }
    }

    public record CrearReglaRequest(
            @NotNull ReglaDeteccion.Campo campo,
            @NotBlank @Size(max = 120) String valor,
            @NotNull ReglaDeteccion.Accion accion,
            ReglaDeteccion.Destino destino,
            @Size(max = 30) String categoria,
            @Size(max = 120) String nombre,
            UUID objetivoId) {
    }

    public record AceptarRequest(
            @NotNull ReglaDeteccion.Destino destino,
            @Size(max = 120) String descripcion,
            com.axchisan.gastos.dominio.CategoriaGasto categoria,
            com.axchisan.gastos.dominio.TipoIngreso tipoIngreso,
            com.axchisan.gastos.dominio.MedioPago medio,
            UUID deudaId,
            UUID mesId,
            Boolean siempre,
            // El gasto del mes que se paga (destino PAGO).
            UUID gastoId,
            // La otra cuenta propia de un traslado (destino TRASLADO).
            UUID cuentaId) {
    }
}

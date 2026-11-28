package com.axchisan.gastos.api;

import com.axchisan.gastos.dominio.Traslado;
import com.axchisan.gastos.seguridad.UsuarioActual;
import com.axchisan.gastos.servicio.ServicioTraslados;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/traslados")
@Tag(name = "Traslados", description = "Plata que pasa de una cuenta propia a otra")
public class TrasladosController {

    private final ServicioTraslados traslados;

    public TrasladosController(ServicioTraslados traslados) {
        this.traslados = traslados;
    }

    /** @param id identificador generado por la app al apuntar sin conexión; opcional */
    public record CrearTrasladoRequest(UUID id,
                                       @NotNull(message = "Falta la cuenta de origen") UUID origenId,
                                       @NotNull(message = "Falta la cuenta de destino") UUID destinoId,
                                       @NotNull @Positive(message = "El monto tiene que ser mayor que cero")
                                       BigDecimal monto,
                                       LocalDate fecha,
                                       @Size(max = 500) String nota) {
    }

    public record TrasladoDto(UUID id, UUID origenId, String origen, UUID destinoId,
                              String destino, BigDecimal monto, LocalDate fecha, String nota) {

        static TrasladoDto de(Traslado t) {
            return new TrasladoDto(t.getId(), t.getOrigen().getId(), t.getOrigen().getNombre(),
                    t.getDestino().getId(), t.getDestino().getNombre(), t.getMonto(),
                    t.getFecha(), t.getNota());
        }
    }

    @PostMapping
    @Operation(summary = "Mueve plata entre dos cuentas propias (retiro, consignación…)")
    public ResponseEntity<TrasladoDto> crear(@Valid @RequestBody CrearTrasladoRequest p) {
        Traslado t = traslados.crear(UsuarioActual.id(), p.id(), p.origenId(), p.destinoId(),
                p.monto(), p.fecha(), p.nota());
        return ResponseEntity.status(HttpStatus.CREATED).body(TrasladoDto.de(t));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Borra un traslado")
    public ResponseEntity<Void> eliminar(@PathVariable UUID id) {
        traslados.eliminar(UsuarioActual.id(), id);
        return ResponseEntity.noContent().build();
    }
}

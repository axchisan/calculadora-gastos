package com.axchisan.gastos.servicio;

import com.axchisan.gastos.dominio.Cuenta;
import com.axchisan.gastos.dominio.TipoCuenta;
import com.axchisan.gastos.dominio.Traslado;
import com.axchisan.gastos.dominio.Usuario;
import com.axchisan.gastos.repositorio.TrasladoRepository;
import com.axchisan.gastos.repositorio.UsuarioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** La plata que se mueve entre cuentas propias: retiros, consignaciones, de banco a billetera. */
@Service
public class ServicioTraslados {

    private final TrasladoRepository traslados;
    private final UsuarioRepository usuarios;
    private final ServicioCuentas cuentas;

    public ServicioTraslados(TrasladoRepository traslados, UsuarioRepository usuarios,
                             ServicioCuentas cuentas) {
        this.traslados = traslados;
        this.usuarios = usuarios;
        this.cuentas = cuentas;
    }

    /**
     * Registra un traslado. Con el identificador de la app, un reenvío de algo apuntado sin
     * conexión devuelve el que ya llegó en lugar de duplicarlo.
     */
    @Transactional
    public Traslado crear(UUID usuarioId, UUID id, UUID origenId, UUID destinoId,
                          BigDecimal monto, LocalDate fecha, String nota) {
        if (id != null) {
            var existente = traslados.buscarConCuentas(id);
            if (existente.isPresent()) {
                if (!existente.get().getUsuario().getId().equals(usuarioId)) {
                    throw new IdentificadorEnUso(id);
                }
                return existente.get();
            }
        }
        if (origenId == null || destinoId == null) {
            throw new IllegalArgumentException("Elige de qué cuenta sale y a cuál llega");
        }
        Cuenta origen = cuentas.buscar(usuarioId, origenId);
        Cuenta destino = cuentas.buscar(usuarioId, destinoId);
        Usuario usuario = usuarios.findById(usuarioId)
                .orElseThrow(() -> new RecursoNoEncontrado("el usuario", usuarioId));
        Traslado t = new Traslado(usuario, origen, destino, monto, fecha);
        t.usarIdentificador(id);
        t.setNota(nota);
        return traslados.save(t);
    }

    @Transactional
    public void eliminar(UUID usuarioId, UUID id) {
        traslados.delete(traslados.buscarDelUsuario(usuarioId, id)
                .orElseThrow(() -> new RecursoNoEncontrado("el traslado", id)));
    }

    /**
     * Cómo llamarlo en la lista: «Sacaste efectivo», «Consignaste efectivo» o «A Nequi».
     */
    public static String titulo(Traslado t) {
        boolean aEfectivo = t.getDestino().getTipo() == TipoCuenta.EFECTIVO;
        boolean deEfectivo = t.getOrigen().getTipo() == TipoCuenta.EFECTIVO;
        if (aEfectivo && !deEfectivo) {
            return "Sacaste efectivo";
        }
        if (deEfectivo && !aEfectivo) {
            return "Consignaste efectivo";
        }
        return "A " + t.getDestino().getNombre();
    }
}

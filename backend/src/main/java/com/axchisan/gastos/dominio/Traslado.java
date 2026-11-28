package com.axchisan.gastos.dominio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Plata que pasa de una cuenta propia a otra: sacar del cajero, consignar el efectivo, mandar del
 * banco a la billetera. No es gasto ni ingreso, así que el disponible del mes no cambia; solo
 * cambia cuánto hay en cada cuenta.
 */
@Entity
@Table(name = "transfers")
public class Traslado {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "origen_id", nullable = false)
    private Cuenta origen;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "destino_id", nullable = false)
    private Cuenta destino;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal monto;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column
    private String nota;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Traslado() {
        // Requerido por JPA.
    }

    public Traslado(Usuario usuario, Cuenta origen, Cuenta destino, BigDecimal monto,
                    LocalDate fecha) {
        if (monto == null || monto.signum() <= 0) {
            throw new IllegalArgumentException("El monto tiene que ser mayor que cero");
        }
        if (origen.getId().equals(destino.getId())) {
            throw new IllegalArgumentException("Elige dos cuentas distintas");
        }
        this.id = Identificadores.nuevo();
        this.usuario = usuario;
        this.origen = origen;
        this.destino = destino;
        this.monto = monto;
        this.fecha = fecha == null ? LocalDate.now() : fecha;
    }

    /** Adopta el identificador que generó la app, para poder reenviarlo sin duplicarlo. */
    public void usarIdentificador(UUID id) {
        if (id != null) {
            this.id = id;
        }
    }

    @PrePersist
    void alCrear() {
        this.createdAt = OffsetDateTime.now();
        if (this.id == null) {
            this.id = Identificadores.nuevo();
        }
    }

    public UUID getId() {
        return id;
    }

    public Usuario getUsuario() {
        return usuario;
    }

    public Cuenta getOrigen() {
        return origen;
    }

    public Cuenta getDestino() {
        return destino;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public LocalDate getFecha() {
        return fecha;
    }

    public String getNota() {
        return nota;
    }

    public void setNota(String nota) {
        this.nota = nota == null || nota.isBlank() ? null : nota.trim();
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}

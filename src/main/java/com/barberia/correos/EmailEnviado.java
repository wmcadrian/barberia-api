package com.barberia.correos;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Registro de un correo (V1) y, mientras está PENDIENTE, su lugar en la cola de envío (V9). */
@Entity
@Table(name = "email_enviado")
public class EmailEnviado {

    private static final int MAXIMO_ERROR = 500;

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false)
    private TipoCorreo tipo;

    @Column(name = "destinatario", nullable = false)
    private String destinatario;

    @Column(name = "cita_id")
    private UUID citaId;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoCorreo estado;

    @Column(name = "intentos", nullable = false)
    private short intentos;

    /** Motivo propio del último fallo: nunca destinatario, enlaces ni mensajes de Brevo. */
    @Column(name = "error")
    private String error;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "enviado_en")
    private Instant enviadoEn;

    @Column(name = "contenido")
    private byte[] contenido;

    @Column(name = "proximo_intento_en")
    private Instant proximoIntentoEn;

    @Column(name = "vence_en")
    private Instant venceEn;

    protected EmailEnviado() {
    }

    EmailEnviado(UUID id, TipoCorreo tipo, String destinatario, UUID citaId, byte[] contenidoCifrado,
                 Instant ahora, Instant venceEn) {
        this.id = id;
        this.tipo = tipo;
        this.destinatario = destinatario;
        this.citaId = citaId;
        this.estado = EstadoCorreo.PENDIENTE;
        this.contenido = contenidoCifrado;
        this.creadoEn = ahora;
        this.proximoIntentoEn = ahora;
        this.venceEn = venceEn;
    }

    /** Cuenta un intento y lo reserva: hasta ese momento ningún otro trabajador lo toma. */
    void tomar(Instant reservadoHasta) {
        intentos++;
        proximoIntentoEn = reservadoHasta;
    }

    void marcarEnviado(Instant ahora, String observacion) {
        estado = EstadoCorreo.ENVIADO;
        enviadoEn = ahora;
        error = observacion;
        contenido = null;
    }

    void reintentar(String motivo, Instant cuando) {
        error = recortar(motivo);
        proximoIntentoEn = cuando;
    }

    /** El fallo no es de este correo (por ejemplo, la API key): el intento no cuenta. */
    void devolver(String motivo, Instant ahora) {
        intentos--;
        reintentar(motivo, ahora);
    }

    void darPorFallido(String motivo) {
        estado = EstadoCorreo.FALLIDO;
        error = recortar(motivo);
        contenido = null;
    }

    private static String recortar(String motivo) {
        return motivo.length() <= MAXIMO_ERROR ? motivo : motivo.substring(0, MAXIMO_ERROR);
    }

    UUID getId() {
        return id;
    }

    TipoCorreo getTipo() {
        return tipo;
    }

    String getDestinatario() {
        return destinatario;
    }

    EstadoCorreo getEstado() {
        return estado;
    }

    int getIntentos() {
        return intentos;
    }

    String getError() {
        return error;
    }

    byte[] getContenido() {
        return contenido;
    }

    Instant getVenceEn() {
        return venceEn;
    }
}

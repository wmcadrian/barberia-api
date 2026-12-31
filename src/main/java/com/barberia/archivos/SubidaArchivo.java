package com.barberia.archivos;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Objetos del almacenamiento que habrá que borrar si nadie los usa. Ver V10 y {@link LimpiezaArchivos}. */
@Entity
@Table(name = "subida_archivo")
class SubidaArchivo {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false)
    private TipoArchivo tipo;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoSubida estado;

    @Column(name = "dueno")
    private UUID dueno;

    @Enumerated(EnumType.STRING)
    @Column(name = "formato")
    private FormatoImagen formato;

    @Column(name = "tamano")
    private Integer tamano;

    @Column(name = "clave_temporal")
    private String claveTemporal;

    @Column(name = "clave_definitiva", nullable = false)
    private String claveDefinitiva;

    @Column(name = "creada_en", nullable = false)
    private Instant creadaEn;

    @Column(name = "borrar_desde", nullable = false)
    private Instant borrarDesde;

    protected SubidaArchivo() {
    }

    private SubidaArchivo(TipoArchivo tipo, EstadoSubida estado, String claveDefinitiva, Instant creadaEn,
                          Instant borrarDesde) {
        this.id = UUID.randomUUID();
        this.tipo = tipo;
        this.estado = estado;
        this.claveDefinitiva = claveDefinitiva;
        this.creadaEn = creadaEn;
        this.borrarDesde = borrarDesde;
    }

    static SubidaArchivo pedida(TipoArchivo tipo, UUID dueno, FormatoImagen formato, int tamano, Instant ahora,
                                Instant borrarDesde) {
        SubidaArchivo subida = new SubidaArchivo(tipo, EstadoSubida.PEDIDA,
                tipo.prefijo() + UUID.randomUUID() + formato.extension(), ahora, borrarDesde);
        subida.dueno = dueno;
        subida.formato = formato;
        subida.tamano = tamano;
        subida.claveTemporal = "temporal/" + tipo.prefijo() + UUID.randomUUID();
        return subida;
    }

    static SubidaArchivo descartada(TipoArchivo tipo, String clave, Instant ahora) {
        return new SubidaArchivo(tipo, EstadoSubida.DESCARTADA, clave, ahora, ahora);
    }

    void pasarA(EstadoSubida nuevo) {
        this.estado = nuevo;
    }

    UUID getId() {
        return id;
    }

    TipoArchivo getTipo() {
        return tipo;
    }

    EstadoSubida getEstado() {
        return estado;
    }

    FormatoImagen getFormato() {
        return formato;
    }

    int getTamano() {
        return tamano;
    }

    String getClaveTemporal() {
        return claveTemporal;
    }

    String getClaveDefinitiva() {
        return claveDefinitiva;
    }

    Instant getCreadaEn() {
        return creadaEn;
    }

    Instant getBorrarDesde() {
        return borrarDesde;
    }
}

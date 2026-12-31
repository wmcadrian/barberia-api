package com.barberia.barberos;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Un servicio de la barbería (F2-01). No se borra: se desactiva y se puede reactivar. Cambiar el precio o
 * la duración no afecta a las citas ya creadas: cada cita guarda su propio precio, inicio y fin.
 */
@Entity
@Table(name = "servicio")
class Servicio {

    @Id
    private UUID id;

    @Column(name = "sede_id", nullable = false, updatable = false)
    private UUID sedeId;

    @Column(name = "nombre", nullable = false, length = 80)
    private String nombre;

    @Column(name = "descripcion", length = 250)
    private String descripcion;

    @Column(name = "duracion_min", nullable = false)
    private short duracionMin;

    @Column(name = "precio", nullable = false, precision = 8, scale = 2)
    private BigDecimal precio;

    @Column(name = "activo", nullable = false)
    private boolean activo;

    @ManyToMany
    @JoinTable(name = "barbero_servicio", joinColumns = @JoinColumn(name = "servicio_id"),
            inverseJoinColumns = @JoinColumn(name = "barbero_id"))
    private Set<Barbero> barberos = new HashSet<>();

    protected Servicio() {
    }

    /** Nace activo. */
    Servicio(UUID sedeId, String nombre, String descripcion, int duracionMin, BigDecimal precio,
             Collection<Barbero> barberos) {
        this.id = UUID.randomUUID();
        this.sedeId = sedeId;
        this.activo = true;
        cambiar(nombre, descripcion, duracionMin, precio, barberos);
    }

    /** Reemplaza todos los datos editables (ya validados por quien llama; la base repite los límites). */
    void cambiar(String nombre, String descripcion, int duracionMin, BigDecimal precio, Collection<Barbero> barberos) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.duracionMin = (short) duracionMin;
        this.precio = precio.setScale(2, RoundingMode.UNNECESSARY);
        // Solo las diferencias: Hibernate no borra ni vuelve a insertar a los que siguen.
        this.barberos.retainAll(barberos);
        this.barberos.addAll(barberos);
    }

    void activar() {
        this.activo = true;
    }

    void desactivar() {
        this.activo = false;
    }

    /**
     * Única definición de "se ofrece al reservar en línea": servicio activo con al menos un barbero activo y
     * con Yape. Vacío si se ofrece.
     */
    Optional<MotivoNoSeOfrece> motivoNoSeOfrece() {
        if (!activo) {
            return Optional.of(MotivoNoSeOfrece.INACTIVO);
        }
        if (barberos.stream().noneMatch(Barbero::isActivo)) {
            return Optional.of(MotivoNoSeOfrece.SIN_BARBEROS);
        }
        if (barberos.stream().noneMatch(b -> b.isActivo() && b.tieneYape())) {
            return Optional.of(MotivoNoSeOfrece.SIN_YAPE);
        }
        return Optional.empty();
    }

    boolean realizadoPor(Barbero barbero) {
        return barberos.contains(barbero);
    }

    UUID getId() {
        return id;
    }

    String getNombre() {
        return nombre;
    }

    String getDescripcion() {
        return descripcion;
    }

    int getDuracionMin() {
        return duracionMin;
    }

    BigDecimal getPrecio() {
        return precio;
    }

    boolean isActivo() {
        return activo;
    }

    /** Barberos que lo realizan (también los inactivos ya asignados), por nombre. */
    List<Barbero> barberosPorNombre() {
        return barberos.stream()
                .sorted(Comparator.comparing(Barbero::getNombre, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Barbero::getId))
                .toList();
    }
}

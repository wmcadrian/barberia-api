package com.barberia.configuracion;

import com.barberia.ZonaNegocio;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * La sede única de la barbería, con las reglas del negocio (F1-06). La crea la migración V6.
 * La columna {@code zona_horaria} no se mapea: la zona es {@link ZonaNegocio} y la base solo admite ese valor.
 */
@Entity
@Table(name = "sede")
class Sede {

    @Id
    private UUID id;

    @Column(name = "nombre", nullable = false, length = 120)
    private String nombre;

    @Column(name = "intervalo_inicio_min", nullable = false)
    private short intervaloInicioMin;

    @Column(name = "margen_min", nullable = false)
    private short margenMin;

    @Column(name = "anticipacion_min", nullable = false)
    private short anticipacionMin;

    @Column(name = "dias_max_adelante", nullable = false)
    private short diasMaxAdelante;

    @Column(name = "adelanto_monto", nullable = false, precision = 8, scale = 2)
    private BigDecimal adelantoMonto;

    @Column(name = "minutos_para_pagar", nullable = false)
    private short minutosParaPagar;

    @Column(name = "horas_para_validar", nullable = false)
    private short horasParaValidar;

    @Column(name = "horas_limite_cancelar", nullable = false)
    private short horasLimiteCancelar;

    @Column(name = "tolerancia_no_asistio_min", nullable = false)
    private short toleranciaNoAsistioMin;

    @Column(name = "max_citas_activas", nullable = false)
    private short maxCitasActivas;

    protected Sede() {
    }

    /**
     * Reemplaza todas las reglas editables (ya validadas por quien llama; la base repite los límites).
     * La zona horaria de {@code r} se ignora: es fija.
     */
    void cambiarReglas(ReglasNegocio r) {
        this.intervaloInicioMin = (short) r.intervaloInicioMin();
        this.margenMin = (short) r.margenMin();
        this.anticipacionMin = (short) r.anticipacionMin();
        this.diasMaxAdelante = (short) r.diasMaxAdelante();
        this.adelantoMonto = r.adelantoMonto().setScale(2, RoundingMode.UNNECESSARY);
        this.minutosParaPagar = (short) r.minutosParaPagar();
        this.horasParaValidar = (short) r.horasParaValidar();
        this.horasLimiteCancelar = (short) r.horasLimiteCancelar();
        this.toleranciaNoAsistioMin = (short) r.toleranciaNoAsistioMin();
        this.maxCitasActivas = (short) r.maxCitasActivas();
    }

    ReglasNegocio reglas() {
        return new ReglasNegocio(ZonaNegocio.ZONA, intervaloInicioMin, margenMin, anticipacionMin,
                diasMaxAdelante, adelantoMonto.setScale(2, RoundingMode.UNNECESSARY), minutosParaPagar,
                horasParaValidar, horasLimiteCancelar, toleranciaNoAsistioMin, maxCitasActivas);
    }

    UUID getId() {
        return id;
    }

    String getNombre() {
        return nombre;
    }
}

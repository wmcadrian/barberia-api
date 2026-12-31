package com.barberia.barberos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import java.util.UUID;
import org.hibernate.validator.constraints.UniqueElements;

/** Cuerpos de petición y respuesta de /api/admin/servicios, /api/admin/barberos y /api/publico/servicios (F2-01). */
public final class ServicioDtos {

    static final int MAX_NOMBRE = 80;
    static final int MAX_DESCRIPCION = 250;
    static final String NO_PERMITIDOS = "tiene caracteres no permitidos";

    /** Espacios de cualquier tipo, incluidos los de Unicode (p. ej. U+00A0). Los mismos que la migración V11. */
    private static final String ESPACIOS = "[\\s\\p{Z}]+";

    private ServicioDtos() {
    }

    /**
     * Datos editables de un servicio; al editar se reemplazan todos. El estado activo no va aquí: se cambia con
     * activar y desactivar. Los textos se limpian antes de validarlos: el nombre queda sin espacios sobrantes
     * y una descripción vacía es null.
     * {@code duracionMin} es decimal solo para rechazar 30.5: como entero, Jackson lo guardaría como 30 sin avisar.
     */
    public record ServicioRequest(
            @NotBlank @Size(max = MAX_NOMBRE, message = "debe tener como máximo 80 caracteres")
            @Pattern(regexp = "[^\\p{Cc}\\p{Cf}\\p{Cs}]*", message = NO_PERMITIDOS) String nombre,
            @Size(max = MAX_DESCRIPCION, message = "debe tener como máximo 250 caracteres")
            @Pattern(regexp = "[[^\\p{Cc}\\p{Cs}]\\n\\t]*", message = NO_PERMITIDOS) String descripcion,
            @NotNull @DuracionServicio BigDecimal duracionMin,
            @NotNull @DecimalMin(value = "10.00", message = "no puede ser menor a S/ 10")
            @ImporteEnRango BigDecimal precio,
            @NotNull @Size(max = 100, message = "debe tener como máximo 100 barberos")
            @UniqueElements(message = "no puede repetir un barbero") List<@NotNull UUID> barberoIds) {

        public ServicioRequest {
            nombre = nombre == null ? null : unicode(recortar(nombre).replaceAll(ESPACIOS, " "), MAX_NOMBRE);
            descripcion = descripcion == null ? null
                    : unicode(recortar(descripcion).replace("\r\n", "\n"), MAX_DESCRIPCION);
            if (descripcion != null && descripcion.isEmpty()) {
                descripcion = null;
            }
        }
    }

    /**
     * Quita los espacios del inicio y del final. Se recorre a mano porque esto corre antes de validar el tamaño y
     * una expresión como {@code \s+$} tarda el cuadrado del largo con muchos espacios intermedios.
     */
    private static String recortar(String texto) {
        int inicio = 0;
        int fin = texto.length();
        while (inicio < fin && esEspacio(texto.charAt(inicio))) {
            inicio++;
        }
        while (fin > inicio && esEspacio(texto.charAt(fin - 1))) {
            fin--;
        }
        return texto.substring(inicio, fin);
    }

    /** Los mismos que {@link #ESPACIOS}. */
    private static boolean esEspacio(char c) {
        return c == ' ' || (c >= '\t' && c <= '\r') || Character.isSpaceChar(c);
    }

    /**
     * Una sola forma para cada letra con tilde: si no, dos nombres que se ven iguales serían distintos. Normalizar
     * acorta un texto como mucho 4 veces y también tarda el cuadrado del largo: si ni así cabe en
     * {@code maximo}, se deja como está y lo rechaza la validación del tamaño.
     */
    private static String unicode(String texto, int maximo) {
        return texto.length() > 4 * maximo ? texto : Normalizer.normalize(texto, Normalizer.Form.NFC);
    }

    /** Un barbero para elegirlo en un servicio. Nunca lleva datos de su Yape. */
    public record BarberoResumen(UUID id, String nombre, boolean activo) {

        static BarberoResumen de(Barbero b) {
            return new BarberoResumen(b.getId(), b.getNombre(), b.isActivo());
        }
    }

    /**
     * Un servicio para el admin. {@code seOfrece}: si aparece al reservar en línea; si no, {@code motivoNoSeOfrece}
     * dice por qué (null si se ofrece). {@code barberos} incluye los inactivos que siguen asignados.
     */
    public record ServicioResponse(
            UUID id,
            String nombre,
            String descripcion,
            int duracionMin,
            BigDecimal precio,
            boolean activo,
            boolean seOfrece,
            MotivoNoSeOfrece motivoNoSeOfrece,
            List<BarberoResumen> barberos) {

        static ServicioResponse de(Servicio s) {
            MotivoNoSeOfrece motivo = s.motivoNoSeOfrece().orElse(null);
            return new ServicioResponse(s.getId(), s.getNombre(), s.getDescripcion(), s.getDuracionMin(), s.getPrecio(),
                    s.isActivo(), motivo == null, motivo,
                    s.barberosPorNombre().stream().map(BarberoResumen::de).toList());
        }
    }

    /** Un servicio que se puede reservar, sin datos internos. */
    public record ServicioPublicoResponse(UUID id, String nombre, String descripcion, int duracionMin,
                                          BigDecimal precio) {

        static ServicioPublicoResponse de(Servicio s) {
            return new ServicioPublicoResponse(s.getId(), s.getNombre(), s.getDescripcion(), s.getDuracionMin(),
                    s.getPrecio());
        }
    }
}

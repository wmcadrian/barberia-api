package com.barberia.correos;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lo que dice un correo, sin formato: {@link PlantillaCorreo} lo convierte en HTML con la marca y en texto
 * plano. Todo es texto normal (nunca HTML): la plantilla lo escapa. Los saltos de línea se respetan.
 *
 * <pre>
 * ContenidoCorreo.titulado("Tu cita está confirmada").parrafo("Hola, Ana:").boton("Ver mi reserva", url).nota("...")
 * </pre>
 */
public final class ContenidoCorreo {

    sealed interface Bloque {
    }

    // Los toString no muestran el contenido: puede llevar enlaces de un solo uso.

    record Parrafo(String texto) implements Bloque {
        @Override
        public String toString() {
            return "Parrafo[...]";
        }
    }

    /**
     * En HTML, un botón con el enlace completo debajo. En texto plano, solo el enlace en su propia línea: el párrafo
     * anterior debe presentarlo.
     */
    record Boton(String etiqueta, String url) implements Bloque {
        @Override
        public String toString() {
            return "Boton[...]";
        }
    }

    /** Recuadro con texto secundario. */
    record Nota(String texto) implements Bloque {
        @Override
        public String toString() {
            return "Nota[...]";
        }
    }

    private final String titulo;
    private final List<Bloque> bloques;

    private ContenidoCorreo(String titulo, List<Bloque> bloques) {
        this.titulo = titulo;
        this.bloques = bloques;
    }

    public static ContenidoCorreo titulado(String titulo) {
        return new ContenidoCorreo(Objects.requireNonNull(titulo, "titulo"), List.of());
    }

    public ContenidoCorreo parrafo(String texto) {
        return con(new Parrafo(Objects.requireNonNull(texto, "texto")));
    }

    /** @param url absoluta, http o https */
    public ContenidoCorreo boton(String etiqueta, String url) {
        Objects.requireNonNull(etiqueta, "etiqueta");
        if (!esUrlWeb(url)) {
            // Sin la URL en el mensaje: puede llevar un token.
            throw new IllegalArgumentException("El enlace de un correo debe ser una URL http(s) absoluta");
        }
        return con(new Boton(etiqueta, url));
    }

    public ContenidoCorreo nota(String texto) {
        return con(new Nota(Objects.requireNonNull(texto, "texto")));
    }

    String titulo() {
        return titulo;
    }

    List<Bloque> bloques() {
        return bloques;
    }

    private ContenidoCorreo con(Bloque bloque) {
        List<Bloque> nuevos = new ArrayList<>(bloques);
        nuevos.add(bloque);
        return new ContenidoCorreo(titulo, List.copyOf(nuevos));
    }

    private static boolean esUrlWeb(String url) {
        try {
            URI uri = new URI(Objects.requireNonNull(url, "url"));
            return uri.getHost() != null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** Sin el contenido: puede llevar enlaces de un solo uso. */
    @Override
    public String toString() {
        return "ContenidoCorreo[" + bloques.size() + " bloques]";
    }
}

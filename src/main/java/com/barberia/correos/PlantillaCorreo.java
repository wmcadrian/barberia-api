package com.barberia.correos;

import com.barberia.correos.ContenidoCorreo.Bloque;
import com.barberia.correos.ContenidoCorreo.Boton;
import com.barberia.correos.ContenidoCorreo.Nota;
import com.barberia.correos.ContenidoCorreo.Parrafo;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * F1-09: plantilla base con la marca. Compone el correo en HTML (tablas y estilos en línea, sin imágenes ni
 * fuentes externas, para que se vea igual en todos los clientes de correo) y en texto plano.
 *
 * Es Java y no un motor de plantillas porque hay una sola estructura y todos los datos pasan por
 * {@link #html(String)}, que los escapa.
 *
 * Los correos con enlaces de un solo uso van en texto plano ({@link TipoCorreo}).
 */
@Component
class PlantillaCorreo {

    static final String AVISO_PIE = "Los enlaces de este correo son personales: no los reenvíes.";

    private static final int MAXIMO_NOMBRE = 70; // límite de Brevo para el nombre del remitente
    private static final String SERIF = "'Playfair Display',Georgia,'Times New Roman',serif";
    private static final String SANS = "Inter,'Helvetica Neue',Helvetica,Arial,sans-serif";

    private final String marca;

    PlantillaCorreo(@Value("${barberia.marca.nombre}") String marca) {
        this.marca = marca.strip();
        if (this.marca.isEmpty() || this.marca.length() > MAXIMO_NOMBRE
                || this.marca.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalStateException("barberia.marca.nombre (MARCA_NOMBRE) debe tener entre 1 y "
                    + MAXIMO_NOMBRE + " caracteres, en una sola línea");
        }
    }

    MensajeCorreo componer(String asunto, ContenidoCorreo contenido, boolean soloTexto) {
        String limpio = sinVariablesDeBrevo(asunto);
        return soloTexto ? new MensajeCorreo(limpio, null, texto(contenido))
                : new MensajeCorreo(limpio, componerHtml(contenido), null);
    }

    /** El correo en texto plano, con la marca y el pie. */
    String texto(ContenidoCorreo contenido) {
        return sinVariablesDeBrevo(componerTexto(contenido));
    }

    private String marcaEnMayusculas() {
        return marca.toUpperCase(Locale.of("es"));
    }

    private String componerTexto(ContenidoCorreo contenido) {
        StringBuilder texto = new StringBuilder();
        texto.append(marcaEnMayusculas()).append("\n\n").append(contenido.titulo()).append("\n\n");
        for (Bloque bloque : contenido.bloques()) {
            texto.append(switch (bloque) {
                case Parrafo p -> p.texto();
                case Boton b -> b.url();
                case Nota n -> n.texto();
            }).append("\n\n");
        }
        return texto.append("--\n").append(marca).append('\n').append(AVISO_PIE).append('\n').toString();
    }

    private String componerHtml(ContenidoCorreo contenido) {
        StringBuilder cuerpo = new StringBuilder();
        for (Bloque bloque : contenido.bloques()) {
            cuerpo.append(switch (bloque) {
                case Parrafo p -> parrafo(p);
                case Boton b -> boton(b);
                case Nota n -> nota(n);
            });
        }
        return """
                <!DOCTYPE html>
                <html lang="es">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <meta name="color-scheme" content="light">
                <title>%1$s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#e9e4d8;">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" bgcolor="#e9e4d8" style="background-color:#e9e4d8;">
                <tr><td align="center" style="padding:24px 12px;">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;max-width:560px;border-collapse:separate;">
                <tr><td align="center" bgcolor="#121212" style="background-color:#121212;border-radius:12px 12px 0 0;padding:22px 24px;font-family:%2$s;font-size:24px;font-weight:700;letter-spacing:1px;color:#c9a24a;">%3$s</td></tr>
                <tr><td bgcolor="#ffffff" style="background-color:#ffffff;border-radius:0 0 12px 12px;padding:28px 24px;font-family:%4$s;font-size:15px;line-height:1.5;color:#121212;">
                <h1 style="margin:0 0 16px;font-family:%2$s;font-size:26px;line-height:1.25;font-weight:700;color:#121212;">%1$s</h1>
                %5$s</td></tr>
                <tr><td align="center" style="padding:18px 24px;font-family:%4$s;font-size:12px;line-height:1.5;color:#6b655a;">%6$s<br>%7$s</td></tr>
                </table>
                </td></tr>
                </table>
                </body>
                </html>
                """.formatted(html(contenido.titulo()), SERIF, html(marcaEnMayusculas()), SANS, cuerpo,
                html(marca), AVISO_PIE);
    }

    private static String parrafo(Parrafo p) {
        return "<p style=\"margin:0 0 16px;\">%s</p>\n".formatted(html(p.texto()));
    }

    /** El enlace también se ve completo y sin etiqueta de enlace, para poder copiarlo si el botón falla. */
    private static String boton(Boton b) {
        return """
                <table role="presentation" cellpadding="0" cellspacing="0" border="0" style="margin:0 0 12px;border-collapse:separate;">
                <tr><td align="center" bgcolor="#c9a24a" style="background-color:#c9a24a;border-radius:10px;">
                <a href="%1$s" style="display:inline-block;padding:13px 24px;font-family:%3$s;font-size:15px;line-height:1.3;font-weight:700;color:#121212;text-decoration:none;border-radius:10px;">%2$s</a>
                </td></tr></table>
                <p style="margin:0 0 16px;font-size:13px;color:#6b655a;word-break:break-all;">%1$s</p>
                """.formatted(html(b.url()), html(b.etiqueta()), SANS);
    }

    private static String nota(Nota n) {
        return """
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="margin:0 0 16px;border-collapse:separate;">
                <tr><td bgcolor="#f5f1e8" style="background-color:#f5f1e8;border-radius:10px;padding:14px 16px;font-family:%s;font-size:14px;line-height:1.5;color:#6b655a;">%s</td></tr></table>
                """.formatted(SANS, html(n.texto()));
    }

    /**
     * Escapa un dato para texto o para un atributo entre comillas dobles. Las llaves también: Brevo sustituye
     * {@code {{variables}}} dentro del cuerpo, y un dato de un cliente no debe poder usarlas.
     */
    static String html(String dato) {
        StringBuilder salida = new StringBuilder(dato.length() + 16);
        for (int i = 0; i < dato.length(); i++) {
            char c = dato.charAt(i);
            switch (c) {
                case '&' -> salida.append("&amp;");
                case '<' -> salida.append("&lt;");
                case '>' -> salida.append("&gt;");
                case '"' -> salida.append("&quot;");
                case '\'' -> salida.append("&#39;");
                case '{' -> salida.append("&#123;");
                case '}' -> salida.append("&#125;");
                case '\n' -> salida.append("<br>");
                default -> {
                    if (!Character.isISOControl(c)) {
                        salida.append(c);
                    }
                }
            }
        }
        return salida.toString();
    }

    /** En texto plano no hay forma de escapar las llaves: se separan. */
    private static String sinVariablesDeBrevo(String texto) {
        return texto.replaceAll("\\{(?=[{%#])", "{ ");
    }
}

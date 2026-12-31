package com.barberia.correos;

import java.security.GeneralSecurityException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Lee los correos que están en la cola (descifrados), para las pruebas de los módulos que los piden. */
@Component
public class CorreosDePrueba {

    public record CorreoRecibido(TipoCorreo tipo, String destinatario, String asunto, String texto, String html) {
    }

    private final EmailEnviadoRepository correos;
    private final CifradorCorreos cifrador;
    private final JsonMapper json;
    private final JdbcTemplate jdbc;

    CorreosDePrueba(EmailEnviadoRepository correos, CifradorCorreos cifrador, JsonMapper json, JdbcTemplate jdbc) {
        this.correos = correos;
        this.cifrador = cifrador;
        this.json = json;
        this.jdbc = jdbc;
    }

    /** Los que siguen pendientes de enviar, del más antiguo al más reciente. */
    public List<CorreoRecibido> enviadosA(String destinatario) {
        return jdbc.queryForList("SELECT id FROM email_enviado WHERE lower(destinatario) = lower(?) "
                        + "AND estado = 'PENDIENTE' ORDER BY creado_en", UUID.class, destinatario)
                .stream().map(id -> leer(correos.findById(id).orElseThrow())).toList();
    }

    private CorreoRecibido leer(EmailEnviado e) {
        try {
            MensajeCorreo m = json.readValue(cifrador.descifrar(e.getContenido(), e.getId(), e.getTipo(),
                    e.getDestinatario()), MensajeCorreo.class);
            return new CorreoRecibido(e.getTipo(), e.getDestinatario(), m.asunto(), m.texto(), m.html());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

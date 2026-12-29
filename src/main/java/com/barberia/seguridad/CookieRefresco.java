package com.barberia.seguridad;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

/**
 * F1-03: cookie que lleva el refresh token. httpOnly (JavaScript no la lee), Secure,
 * SameSite=Strict (el navegador no la manda desde otros sitios) y con la ruta limitada
 * a los endpoints de autenticación. Frontend y API deben compartir dominio registrable
 * (app.dominio / api.dominio); no se usa SameSite=None.
 *
 * Con Secure se llama {@value #NOMBRE_SEGURA}: el prefijo {@code __Secure-} hace que el navegador
 * solo la acepte si llegó por HTTPS con Secure. Sin Secure (solo perfil dev) el prefijo no se
 * puede usar y se llama {@value #NOMBRE_DEV}. Al leerla solo se acepta el nombre de la configuración.
 */
@Component
public class CookieRefresco {

    static final String NOMBRE_SEGURA = "__Secure-refresco_sesion";
    static final String NOMBRE_DEV = "refresco_sesion";
    static final String RUTA = "/api/publico/auth";
    private static final Logger log = LoggerFactory.getLogger(CookieRefresco.class);

    private final boolean segura;
    private final String nombre;

    public CookieRefresco(@Value("${barberia.refresco.cookie-segura}") boolean segura, Environment entorno) {
        this.segura = segura;
        this.nombre = segura ? NOMBRE_SEGURA : NOMBRE_DEV;
        if (!segura) {
            if (!entorno.matchesProfiles("dev")) {
                throw new IllegalStateException("REFRESCO_COOKIE_SEGURA=false solo se permite con el perfil dev.");
            }
            log.warn("La cookie del refresh token se emite sin el atributo Secure (perfil dev).");
        }
    }

    public String nombre() {
        return nombre;
    }

    /** Valor del refresh token que mandó el navegador, o {@code null} si no vino la cookie. */
    public String leer(HttpServletRequest peticion) {
        Cookie c = WebUtils.getCookie(peticion, nombre);
        return c == null ? null : c.getValue();
    }

    /** La cookie dura lo mismo que el refresh token. */
    public ResponseCookie crear(String valor, Instant venceEn) {
        Duration vida = Duration.between(Instant.now(), venceEn);
        return base(valor).maxAge(vida.isNegative() ? Duration.ZERO : vida).build();
    }

    public ResponseCookie borrar() {
        return base("").maxAge(Duration.ZERO).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String valor) {
        return ResponseCookie.from(nombre, valor)
                .httpOnly(true)
                .secure(segura)
                .sameSite("Strict")
                .path(RUTA);
    }
}

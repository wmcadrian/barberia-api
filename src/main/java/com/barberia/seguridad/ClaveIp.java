package com.barberia.seguridad;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * F1-03: clave de IP para los límites de intentos. Un cliente IPv6 suele tener un /64 entero
 * y podría cambiar de dirección en cada intento, así que IPv6 se agrupa por su prefijo /64.
 * IPv4 se usa tal cual; una IPv4 mapeada en IPv6 ({@code ::ffff:1.2.3.4}) cuenta como la IPv4.
 */
final class ClaveIp {

    private ClaveIp() {
    }

    static String de(String ip) {
        if (ip == null || ip.isBlank()) {
            return "desconocida";
        }
        String limpia = ip.trim();
        if (limpia.indexOf(':') < 0) {
            return limpia;
        }
        if (limpia.startsWith("[") && limpia.endsWith("]")) {
            limpia = limpia.substring(1, limpia.length() - 1);
        }
        InetAddress direccion;
        try {
            // Entre corchetes Java exige un literal IPv6: nunca consulta DNS.
            direccion = InetAddress.getByName("[" + limpia + "]");
        } catch (UnknownHostException | IllegalArgumentException e) {
            return limpia;
        }
        if (direccion instanceof Inet4Address) {
            return direccion.getHostAddress();
        }
        if (direccion instanceof Inet6Address) {
            byte[] b = direccion.getAddress();
            return String.format("%x:%x:%x:%x::/64",
                    grupo(b, 0), grupo(b, 2), grupo(b, 4), grupo(b, 6));
        }
        return limpia;
    }

    private static int grupo(byte[] b, int i) {
        return ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }
}

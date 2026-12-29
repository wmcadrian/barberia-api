package com.barberia.correos;

import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Doble de prueba de {@link EnvioCorreos}: guarda los correos en memoria para leerlos en las pruebas. */
@Component
@Primary
public class CorreosDePrueba implements EnvioCorreos {

    private final List<CorreoSaliente> enviados = new ArrayList<>();

    @Override
    public synchronized void enviar(CorreoSaliente correo) {
        enviados.add(correo);
    }

    public synchronized List<CorreoSaliente> enviadosA(String destinatario) {
        return enviados.stream().filter(c -> c.destinatario().equalsIgnoreCase(destinatario)).toList();
    }
}

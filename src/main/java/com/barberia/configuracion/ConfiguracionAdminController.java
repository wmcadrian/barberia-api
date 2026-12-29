package com.barberia.configuracion;

import com.barberia.configuracion.ConfiguracionDtos.FeriadoRequest;
import com.barberia.configuracion.ConfiguracionDtos.FeriadoResponse;
import com.barberia.configuracion.ConfiguracionDtos.HorarioRequest;
import com.barberia.configuracion.ConfiguracionDtos.HorarioResponse;
import com.barberia.configuracion.ConfiguracionDtos.ReglasRequest;
import com.barberia.configuracion.ConfiguracionDtos.ReglasResponse;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** F1-06: el admin configura reglas, horario de apertura y feriados (solo rol ADMIN, por la ruta). */
@RestController
@RequestMapping("/api/admin/configuracion")
public class ConfiguracionAdminController {

    private final ConfiguracionAdminService configuracion;

    public ConfiguracionAdminController(ConfiguracionAdminService configuracion) {
        this.configuracion = configuracion;
    }

    @GetMapping("/reglas")
    public ReglasResponse reglas() {
        return configuracion.reglas();
    }

    @PutMapping("/reglas")
    public ReglasResponse cambiarReglas(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ReglasRequest req) {
        return configuracion.cambiarReglas(usuario(jwt), req);
    }

    @GetMapping("/horario")
    public HorarioResponse horario() {
        return configuracion.horario();
    }

    @PutMapping("/horario")
    public HorarioResponse reemplazarHorario(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody HorarioRequest req) {
        return configuracion.reemplazarHorario(usuario(jwt), req);
    }

    @GetMapping("/feriados")
    public List<FeriadoResponse> feriados(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde) {
        return configuracion.feriados(desde);
    }

    @PostMapping("/feriados")
    @ResponseStatus(HttpStatus.CREATED)
    public FeriadoResponse crearFeriado(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FeriadoRequest req) {
        return configuracion.crearFeriado(usuario(jwt), req);
    }

    @DeleteMapping("/feriados/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrarFeriado(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        configuracion.borrarFeriado(usuario(jwt), id);
    }

    private static UUID usuario(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}

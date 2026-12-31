package com.barberia.barberos;

import com.barberia.ManejadorErrores;
import com.barberia.auditoria.AccionAuditoria;
import com.barberia.auditoria.Actor;
import com.barberia.auditoria.AuditoriaService;
import com.barberia.auditoria.EntidadAuditada;
import com.barberia.barberos.ServicioDtos.ServicioRequest;
import com.barberia.barberos.ServicioDtos.ServicioResponse;
import com.barberia.barberos.ValoresAuditados.ServicioAuditado;
import com.barberia.configuracion.ConfiguracionService;
import com.barberia.seguridad.CuentaService;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * F2-01: el admin crea, edita, desactiva y reactiva servicios. Cada cambio bloquea la fila del servicio y
 * deja su registro de auditoría en la misma transacción. Si un cambio no altera nada, no se audita.
 */
@Service
public class ServicioAdminService {

    static final String ENTIDAD = EntidadAuditada.SERVICIO.name();
    static final String INDICE_NOMBRE = "ux_servicio_nombre";

    static final String NO_EXISTE = "El servicio no existe";
    static final String NOMBRE_REPETIDO = "Ya existe un servicio con ese nombre";
    static final String NOMBRE_REPETIDO_INACTIVO =
            "Ya existe un servicio con ese nombre, pero está inactivo. Reactívalo o usa otro nombre.";
    static final String BARBERO_NO_EXISTE = "incluye un barbero que no existe";
    static final String BARBERO_INACTIVO = "no se puede asignar un barbero inactivo";

    private final ServicioRepository servicios;
    private final BarberoRepository barberos;
    private final ConfiguracionService configuracion;
    private final AuditoriaService auditoria;
    private final CuentaService cuentas;

    public ServicioAdminService(ServicioRepository servicios, BarberoRepository barberos,
                                ConfiguracionService configuracion, AuditoriaService auditoria, CuentaService cuentas) {
        this.servicios = servicios;
        this.barberos = barberos;
        this.configuracion = configuracion;
        this.auditoria = auditoria;
        this.cuentas = cuentas;
    }

    /** Todos, también los inactivos, por nombre. */
    @Transactional(readOnly = true)
    public List<ServicioResponse> listar() {
        return servicios.todosConBarberos().stream().map(ServicioResponse::de).toList();
    }

    @Transactional(readOnly = true)
    public ServicioResponse ver(UUID id) {
        return ServicioResponse.de(servicios.findById(id).orElseThrow(ServicioAdminService::noExiste));
    }

    @Transactional
    public ServicioResponse crear(UUID usuarioId, ServicioRequest req) {
        List<Barbero> elegidos = barberosElegidos(req.barberoIds(), b -> false);
        exigirNombreLibre(req.nombre(), null);
        Servicio servicio = new Servicio(configuracion.sedeId(), req.nombre(), req.descripcion(),
                req.duracionMin().intValueExact(), req.precio(), elegidos);
        guardar(servicio);
        auditoria.registrar(actor(usuarioId), ENTIDAD, servicio.getId().toString(), AccionAuditoria.CREAR,
                null, ServicioAuditado.de(servicio));
        return ServicioResponse.de(servicio);
    }

    /** Reemplaza los datos editables; las citas ya creadas conservan su precio y sus horas. */
    @Transactional
    public ServicioResponse cambiar(UUID usuarioId, UUID id, ServicioRequest req) {
        return modificar(usuarioId, id, servicio -> {
            List<Barbero> elegidos = barberosElegidos(req.barberoIds(), servicio::realizadoPor);
            exigirNombreLibre(req.nombre(), id);
            servicio.cambiar(req.nombre(), req.descripcion(), req.duracionMin().intValueExact(), req.precio(), elegidos);
        });
    }

    @Transactional
    public ServicioResponse activar(UUID usuarioId, UUID id) {
        return modificar(usuarioId, id, Servicio::activar);
    }

    @Transactional
    public ServicioResponse desactivar(UUID usuarioId, UUID id) {
        return modificar(usuarioId, id, Servicio::desactivar);
    }

    private ServicioResponse modificar(UUID usuarioId, UUID id, Consumer<Servicio> cambio) {
        Servicio servicio = servicios.paraActualizar(id).orElseThrow(ServicioAdminService::noExiste);
        ServicioAuditado antes = ServicioAuditado.de(servicio);
        cambio.accept(servicio);
        ServicioAuditado despues = ServicioAuditado.de(servicio);
        if (!antes.equals(despues)) {
            guardar(servicio);
            auditoria.registrar(actor(usuarioId), ENTIDAD, id.toString(), AccionAuditoria.ACTUALIZAR, antes, despues);
        }
        return ServicioResponse.de(servicio);
    }

    /**
     * Los barberos pedidos (sin repetidos: lo valida el DTO). Todos deben existir, y uno inactivo solo se
     * acepta si {@code yaAsignado}: así editar un servicio no obliga a quitarlo, pero no se añade de nuevo.
     */
    private List<Barbero> barberosElegidos(List<UUID> ids, Predicate<Barbero> yaAsignado) {
        List<Barbero> elegidos = barberos.findAllById(ids);
        if (elegidos.size() != ids.size()) {
            throw ManejadorErrores.campoInvalido("barberoIds", BARBERO_NO_EXISTE);
        }
        if (elegidos.stream().anyMatch(b -> !b.isActivo() && !yaAsignado.test(b))) {
            throw ManejadorErrores.campoInvalido("barberoIds", BARBERO_INACTIVO);
        }
        return elegidos;
    }

    /** Ningún otro servicio, activo o no, puede llamarse igual. {@code propioId}: el que se edita, o null al crear. */
    private void exigirNombreLibre(String nombre, UUID propioId) {
        servicios.porNombre(nombre)
                .filter(otro -> !otro.getId().equals(propioId))
                .ifPresent(otro -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            otro.isActivo() ? NOMBRE_REPETIDO : NOMBRE_REPETIDO_INACTIVO);
                });
    }

    /** El índice único cubre a dos admins que guardan el mismo nombre a la vez. */
    private void guardar(Servicio servicio) {
        try {
            servicios.saveAndFlush(servicio);
        } catch (DataIntegrityViolationException e) {
            String causa = e.getMostSpecificCause().getMessage();
            if (causa != null && causa.contains(INDICE_NOMBRE)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, NOMBRE_REPETIDO);
            }
            throw e;
        }
    }

    private static ResponseStatusException noExiste() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, NO_EXISTE);
    }

    private Actor actor(UUID usuarioId) {
        return Actor.usuario(usuarioId, cuentas.nombreVisible(usuarioId));
    }
}

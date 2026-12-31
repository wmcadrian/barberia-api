package com.barberia;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Errores de toda la API en formato Problem Details, con el {@code detail} en español.
 * Reemplaza al manejador por defecto de {@code spring.mvc.problemdetails.enabled} y conserva
 * su comportamiento para lo demás (ResponseStatusException, ErrorResponseException, etc.).
 *
 * Errores de validación (400): además del {@code detail}, la propiedad {@code errores}
 * lista cada campo inválido para que el frontend lo marque en el formulario.
 */
@RestControllerAdvice
public class ManejadorErrores extends ResponseEntityExceptionHandler {

    static final String DATOS_INVALIDOS = "Revisa los datos enviados";
    static final String TIPO_INCORRECTO = "tiene un tipo incorrecto";
    static final String CUERPO_INVALIDO = "El cuerpo de la petición no es un JSON válido o tiene valores con un tipo incorrecto";

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<ErrorCampo> errores = ex.getBindingResult().getAllErrors().stream()
                .map(ManejadorErrores::aErrorCampo)
                .sorted(Comparator.comparing(ErrorCampo::campo, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ErrorCampo::mensaje, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        String resumen = errores.stream()
                .map(e -> e.campo() == null ? e.mensaje() : e.campo() + ": " + e.mensaje())
                .collect(Collectors.joining("; "));

        ProblemDetail problema = ex.getBody();
        problema.setDetail(resumen.isEmpty() ? DATOS_INVALIDOS : DATOS_INVALIDOS + ". " + resumen);
        problema.setProperty("errores", errores);
        return handleExceptionInternal(ex, problema, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(status, CUERPO_INVALIDO);
        return handleExceptionInternal(ex, problema, headers, status, request);
    }

    /**
     * Un parámetro de la ruta o de la consulta con un tipo incorrecto (p. ej. un id que no es UUID o
     * una fecha mal escrita): 400 con el nombre del parámetro (sale del código, no de la petición),
     * sin repetir el valor enviado ni nombres de clases.
     */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        String nombre = ex instanceof MethodArgumentTypeMismatchException m ? m.getName() : ex.getPropertyName();
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(status, nombre == null
                ? "Un parámetro " + TIPO_INCORRECTO
                : "El parámetro '" + nombre + "' " + TIPO_INCORRECTO);
        if (nombre != null) {
            problema.setProperty("errores", List.of(new ErrorCampo(nombre, TIPO_INCORRECTO)));
        }
        return handleExceptionInternal(ex, problema, headers, status, request);
    }

    /**
     * Para los services: un campo inválido que solo se puede comprobar con la base (p. ej. un id que no existe).
     * 400 con el mismo formato que {@code @Valid}.
     */
    public static ResponseStatusException campoInvalido(String campo, String mensaje) {
        ResponseStatusException error = new ResponseStatusException(HttpStatus.BAD_REQUEST,
                DATOS_INVALIDOS + ". " + campo + ": " + mensaje);
        error.getBody().setProperty("errores", List.of(new ErrorCampo(campo, mensaje)));
        return error;
    }

    /** Un fallo de conversión (binding) no expone el valor enviado ni nombres de clases. */
    private static ErrorCampo aErrorCampo(ObjectError error) {
        if (error instanceof FieldError campo) {
            String mensaje = campo.isBindingFailure() ? TIPO_INCORRECTO : campo.getDefaultMessage();
            return new ErrorCampo(campo.getField(), mensaje);
        }
        return new ErrorCampo(null, error.getDefaultMessage());
    }

    /** Un error de validación: {@code campo} es null si el error es de todo el objeto. */
    public record ErrorCampo(String campo, String mensaje) {
    }
}

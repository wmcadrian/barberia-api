package com.barberia;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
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

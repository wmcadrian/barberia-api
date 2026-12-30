package com.barberia;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/**
 * Respuesta paginada de la API ({@code ?pagina=0&tamano=20}). Forma estable para el frontend,
 * independiente de cómo Spring serializa {@link Page}.
 *
 * @param contenido      elementos de esta página
 * @param pagina         número de página (desde 0)
 * @param tamano         tamaño de página pedido
 * @param totalElementos total de elementos con los filtros aplicados
 * @param totalPaginas   total de páginas (0 si no hay elementos)
 */
public record Pagina<T>(List<T> contenido, int pagina, int tamano, long totalElementos, int totalPaginas) {

    public static <E, T> Pagina<T> de(Page<E> pagina, Function<E, T> convertir) {
        return new Pagina<>(pagina.getContent().stream().map(convertir).toList(), pagina.getNumber(),
                pagina.getSize(), pagina.getTotalElements(), pagina.getTotalPages());
    }
}

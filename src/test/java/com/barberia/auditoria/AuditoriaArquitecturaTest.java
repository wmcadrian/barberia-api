package com.barberia.auditoria;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.Entity;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

/**
 * Lo que se guarda en la auditoría no puede ser un objeto cualquiera (Ley 29733): solo records
 * propios que implementan {@link ValorAuditable}, nunca entidades JPA ni DTOs de la API.
 */
class AuditoriaArquitecturaTest {

    @Test
    void registrarSoloAceptaValoresAuditables() {
        List<Method> publicos = Arrays.stream(AuditoriaService.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .toList();
        assertThat(publicos).extracting(Method::getName).containsExactly("registrar");
        assertThat(publicos.getFirst().getParameterTypes()).containsExactly(Actor.class, String.class, String.class,
                AccionAuditoria.class, ValorAuditable.class, ValorAuditable.class);
    }

    @Test
    void losValoresAuditablesSonRecordsQueNoSonEntidadesNiDtos() throws Exception {
        var escaner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(
                    org.springframework.beans.factory.annotation.AnnotatedBeanDefinition definicion) {
                return true;   // también clases anidadas y no públicas
            }
        };
        escaner.addIncludeFilter(new AssignableTypeFilter(ValorAuditable.class));

        List<Class<?>> valores = new java.util.ArrayList<>();
        for (BeanDefinition definicion : escaner.findCandidateComponents("com.barberia")) {
            Class<?> clase = ClassUtils.forName(definicion.getBeanClassName(), getClass().getClassLoader());
            if (clase != ValorAuditable.class) {
                valores.add(clase);
            }
        }

        assertThat(valores).as("deben existir los valores auditados de la configuración")
                .anyMatch(c -> c.getName().startsWith("com.barberia.configuracion."));
        assertThat(valores).allSatisfy(c -> {
            assertThat(c.isRecord()).as("%s debe ser un record", c.getName()).isTrue();
            assertThat(c.isAnnotationPresent(Entity.class)).as("%s no puede ser una entidad", c.getName()).isFalse();
            assertThat(c.getSimpleName()).as("%s no puede ser un DTO de la API", c.getName())
                    .doesNotEndWith("Request").doesNotEndWith("Response");
            assertThat(c.getEnclosingClass() == null ? "" : c.getEnclosingClass().getSimpleName())
                    .as("%s no puede estar entre los DTOs de la API", c.getName()).doesNotEndWith("Dtos");
        });
    }
}

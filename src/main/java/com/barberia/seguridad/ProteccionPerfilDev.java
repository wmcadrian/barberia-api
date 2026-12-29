package com.barberia.seguridad;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * F1-03: el perfil dev trae secretos de desarrollo, cookie sin Secure y datos de prueba.
 * Si se activa por error en Railway (donde siempre existe la variable RAILWAY_ENVIRONMENT),
 * la aplicación no arranca.
 *
 * Es un {@link BeanFactoryPostProcessor} para que se cree antes que cualquier otro bean:
 * así falla antes de que Flyway cargue la semilla de desarrollo en la base de Railway.
 */
@Component
public class ProteccionPerfilDev implements BeanFactoryPostProcessor, EnvironmentAware {

    static final String VARIABLE_RAILWAY = "RAILWAY_ENVIRONMENT";

    @Override
    public void setEnvironment(Environment entorno) {
        verificar(entorno);
    }

    static void verificar(Environment entorno) {
        if (entorno.matchesProfiles("dev") && entorno.containsProperty(VARIABLE_RAILWAY)) {
            throw new IllegalStateException("El perfil dev no se puede usar en Railway (existe la variable "
                    + VARIABLE_RAILWAY + "). Quita \"dev\" de SPRING_PROFILES_ACTIVE en ese despliegue.");
        }
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        // La comprobación se hace en setEnvironment, al crear el bean.
    }
}

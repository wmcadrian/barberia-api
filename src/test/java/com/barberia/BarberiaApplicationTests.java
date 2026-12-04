package com.barberia;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class BarberiaApplicationTests {

    @Test
    void elContextoArrancaYLasMigracionesSeAplican() {
        // Si Flyway falla o Hibernate no valida el esquema, el contexto no arranca.
    }
}

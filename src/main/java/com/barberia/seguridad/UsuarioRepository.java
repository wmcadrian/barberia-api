package com.barberia.seguridad;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UsuarioRepository extends JpaRepository<Usuario, UUID> {

    Optional<Usuario> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /** Con bloqueo de fila (F1-05): dos cambios de contraseña simultáneos no pierden un incremento de versión. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.id = :id")
    Optional<Usuario> buscarParaActualizar(@Param("id") UUID id);

    /** Solo la versión de credenciales, para validar access tokens (F1-05). */
    @Query("select u.versionCredenciales from Usuario u where u.id = :id")
    Optional<Integer> versionCredenciales(@Param("id") UUID id);
}

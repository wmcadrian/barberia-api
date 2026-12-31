package com.barberia;

import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/** Almacenamiento compatible con S3 (VersityGW) que hace de Cloudflare R2, con un bucket ya creado. */
public final class ServidorS3 extends GenericContainer<ServidorS3> {

    private static final int PUERTO = 7070;

    public ServidorS3(String bucket, String idClave, String secreto) {
        super(DockerImageName.parse(
                "versity/versitygw:v1.12.0@sha256:6c597c8e9f7aa4ea25ebc1c414349949d1b385a08eac84705e1ec2a876bb8158"));
        withEnv(Map.of("ROOT_ACCESS_KEY", idClave, "ROOT_SECRET_KEY", secreto, "VGW_ALLOW_ANY_REGION", "true"));
        // El almacenamiento es una carpeta: una subcarpeta es un bucket.
        withCopyToContainer(Transferable.of(""), "/tmp/datos/" + bucket + "/.inicio");
        withCommand("posix", "/tmp/datos");
        withExposedPorts(PUERTO);
        waitingFor(Wait.forListeningPort());
    }

    public String url() {
        return "http://" + getHost() + ":" + getMappedPort(PUERTO);
    }
}

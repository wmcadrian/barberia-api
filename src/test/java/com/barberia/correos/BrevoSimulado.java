package com.barberia.correos;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Servidor HTTP local que hace de Brevo. Sin respuestas programadas, acepta todo con 201. */
final class BrevoSimulado implements AutoCloseable {

    record Peticion(String metodo, String ruta, Map<String, List<String>> cabeceras, String cuerpo) {

        String cabecera(String nombre) {
            return cabeceras.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(nombre))
                    .map(e -> e.getValue().getFirst()).findFirst().orElse(null);
        }
    }

    private record Respuesta(int codigo, String cuerpo, Map<String, String> cabeceras, CountDownLatch soltar) {
    }

    private static final Respuesta ACEPTADO = new Respuesta(201, "{\"messageId\":\"<1@brevo.test>\"}", Map.of(), null);

    private final Queue<Respuesta> programadas = new ConcurrentLinkedQueue<>();
    private final List<Peticion> peticiones = new CopyOnWriteArrayList<>();
    private final BlockingQueue<Peticion> avisos = new LinkedBlockingQueue<>();
    private final List<CountDownLatch> retenidas = new CopyOnWriteArrayList<>();
    private final ExecutorService hilos = Executors.newCachedThreadPool();
    private final HttpServer servidor;

    BrevoSimulado() {
        try {
            servidor = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        servidor.createContext("/", this::atender);
        servidor.setExecutor(hilos);
        servidor.start();
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/v3";
    }

    BrevoSimulado responder(int codigo, String cuerpo) {
        programadas.add(new Respuesta(codigo, cuerpo, Map.of(), null));
        return this;
    }

    BrevoSimulado responderCon(int codigo, String cabecera, String valor) {
        programadas.add(new Respuesta(codigo, "", Map.of(cabecera, valor), null));
        return this;
    }

    /** La siguiente petición se recibe, pero no se contesta (201) hasta soltar el pestillo devuelto. */
    CountDownLatch retener() {
        CountDownLatch soltar = new CountDownLatch(1);
        retenidas.add(soltar);
        programadas.add(new Respuesta(201, "{}", Map.of(), soltar));
        return soltar;
    }

    List<Peticion> peticiones() {
        return List.copyOf(peticiones);
    }

    /** Espera a que llegue una petición más. */
    Peticion esperarPeticion() throws InterruptedException {
        Peticion p = avisos.poll(30, TimeUnit.SECONDS);
        if (p == null) {
            throw new AssertionError("Brevo no recibió ninguna petición");
        }
        return p;
    }

    private void atender(HttpExchange intercambio) throws IOException {
        try (intercambio) {
            Peticion p = new Peticion(intercambio.getRequestMethod(), intercambio.getRequestURI().getPath(),
                    Map.copyOf(intercambio.getRequestHeaders()),
                    new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Respuesta programada = programadas.poll();
            Respuesta r = programada == null ? ACEPTADO : programada;
            peticiones.add(p);
            avisos.add(p);
            if (r.soltar() != null) {
                r.soltar().await();
            }
            r.cabeceras().forEach(intercambio.getResponseHeaders()::add);
            byte[] cuerpo = r.cuerpo().getBytes(StandardCharsets.UTF_8);
            intercambio.sendResponseHeaders(r.codigo(), cuerpo.length == 0 ? -1 : cuerpo.length);
            intercambio.getResponseBody().write(cuerpo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        retenidas.forEach(CountDownLatch::countDown);
        servidor.stop(0);
        hilos.shutdownNow();
    }
}

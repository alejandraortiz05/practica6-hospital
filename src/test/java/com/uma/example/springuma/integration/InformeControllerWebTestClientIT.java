package com.uma.example.springuma.integration;

import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.reactive.server.FluxExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

import com.uma.example.springuma.integration.base.AbstractIntegration;
import com.uma.example.springuma.model.Imagen;
import com.uma.example.springuma.model.Informe;
import com.uma.example.springuma.model.Medico;
import com.uma.example.springuma.model.Paciente;

import jakarta.annotation.PostConstruct;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class InformeControllerWebTestClientIT extends AbstractIntegration {

    @LocalServerPort
    private Integer port;

    private WebTestClient testClient;

    private Medico medico;
    private Paciente paciente;
    private Imagen imagen;
    private Informe informe;

    // ID real asignado por la BD a la imagen creada en setUp
    private long imagenIdReal;

    @PostConstruct
    public void init() {
        testClient = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofMillis(300000))
                .build();
    }

    @BeforeEach
    void setUp() {
        medico = new Medico();
        medico.setNombre("Miguel");
        medico.setId(1L);
        medico.setDni("835");
        medico.setEspecialidad("Ginecologo");

        paciente = new Paciente();
        paciente.setId(1L);
        paciente.setNombre("Maria");
        paciente.setDni("888");
        paciente.setEdad(20);
        paciente.setCita("Ginecologia");
        paciente.setMedico(medico);

        imagen = new Imagen();
        imagen.setId(1L);
        imagen.setPaciente(paciente);

        // Crea médico
        testClient.post().uri("/medico")
                .body(Mono.just(medico), Medico.class)
                .exchange()
                .expectStatus().isCreated();

        // Crea paciente
        testClient.post().uri("/paciente")
                .body(Mono.just(paciente), Paciente.class)
                .exchange()
                .expectStatus().isCreated();

        // Sube imagen
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("image", new FileSystemResource(
                Paths.get("src/test/resources/healthy.png").toFile()));
        builder.part("paciente", paciente);

        testClient.post().uri("/imagen")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(builder.build()))
                .exchange()
                .expectStatus().isOk();

        // Recuperamos el ID real que la BD asignó a la imagen
        FluxExchangeResult<Imagen> listResult = testClient.get()
                .uri("/imagen/paciente/" + paciente.getId())
                .exchange()
                .expectStatus().isOk()
                .returnResult(Imagen.class);

        List<Imagen> imagenes = listResult.getResponseBody().collectList().block();
        assertNotNull(imagenes);
        assertFalse(imagenes.isEmpty());
        imagenIdReal = imagenes.get(0).getId();
        imagen.setId(imagenIdReal);

        // Preparamos el informe de prueba
        informe = new Informe();
        informe.setPrediccion("No cancer");
        informe.setContenido("Tejido sano detectado");
        informe.setImagen(imagen);
    }

    // ─── Tests ──────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Crear informe y recuperarlo por ID")
    void crearInforme_recuperaPorId() {
        // Crear informe
        testClient.post().uri("/informe")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Mono.just(informe), Informe.class)
                .exchange()
                .expectStatus().isCreated();

        // Recuperar el listado de informes de la imagen para obtener el ID real
        FluxExchangeResult<Informe> listResult = testClient.get()
                .uri("/informe/imagen/" + imagenIdReal)
                .exchange()
                .expectStatus().isOk()
                .returnResult(Informe.class);

        List<Informe> informes = listResult.getResponseBody().collectList().block();
        assertNotNull(informes);
        assertFalse(informes.isEmpty(), "Debe existir al menos un informe");

        long informeId = informes.get(0).getId();

        // Recuperar por ID y verificar datos
        testClient.get().uri("/informe/" + informeId)
                .exchange()
                .expectStatus().isOk()
                .expectBody(Informe.class)
                .value(i -> {
                    assertEquals("Tejido sano detectado", i.getContenido());
                    assertTrue(i.getPrediccion().contains("Cancer"), "La predicción debe contener el JSON con el status");
                });
    }

    @Test
    @DisplayName("Listar informes asociados a una imagen")
    void listarInformes_deImagen() {
        // Crear informe
        testClient.post().uri("/informe")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Mono.just(informe), Informe.class)
                .exchange()
                .expectStatus().isCreated();

        // Verificar que aparece en el listado de la imagen
        FluxExchangeResult<Informe> result = testClient.get()
                .uri("/informe/imagen/" + imagenIdReal)
                .exchange()
                .expectStatus().isOk()
                .returnResult(Informe.class);

        List<Informe> informes = result.getResponseBody().collectList().block();
        assertNotNull(informes);
        assertEquals(1, informes.size());
        assertEquals("Tejido sano detectado", informes.get(0).getContenido());
    }

    @Test
    @DisplayName("Eliminar informe y comprobar que desaparece")
    void eliminarInforme_noAparceEnListado() {
        // Crear informe
        testClient.post().uri("/informe")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Mono.just(informe), Informe.class)
                .exchange()
                .expectStatus().isCreated();

        // Obtener ID real
        FluxExchangeResult<Informe> listResult = testClient.get()
                .uri("/informe/imagen/" + imagenIdReal)
                .exchange()
                .returnResult(Informe.class);

        List<Informe> informes = listResult.getResponseBody().collectList().block();
        assertNotNull(informes);
        assertFalse(informes.isEmpty());
        long informeId = informes.get(0).getId();

        // Eliminar
        testClient.delete().uri("/informe/" + informeId)
                .exchange()
                .expectStatus().isNoContent();

        // Comprobar que ya no está en la lista
        FluxExchangeResult<Informe> afterDelete = testClient.get()
                .uri("/informe/imagen/" + imagenIdReal)
                .exchange()
                .expectStatus().isOk()
                .returnResult(Informe.class);

        List<Informe> informesPostDelete = afterDelete.getResponseBody().collectList().block();
        assertNotNull(informesPostDelete);
        assertTrue(informesPostDelete.isEmpty(), "La lista de informes debe estar vacía tras el borrado");
    }
}
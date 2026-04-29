package com.uma.example.springuma.integration;

import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;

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
import com.uma.example.springuma.model.Medico;
import com.uma.example.springuma.model.Paciente;

import jakarta.annotation.PostConstruct;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class ImagenControllerWebTestClientIT extends AbstractIntegration {

    @LocalServerPort
    private Integer port;

    private WebTestClient testClient;

    private Paciente paciente;
    private Medico medico;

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

        // Crea médico
        testClient.post().uri("/medico") // define la ruta HTTP a la que se va a hacer la petición (endpoint)
                .body(Mono.just(medico), Medico.class)
                .exchange() // envía la petición HTTP al servidor
                .expectStatus().isCreated();

        // Crea paciente
        testClient.post().uri("/paciente")
                .body(Mono.just(paciente), Paciente.class)
                .exchange()
                .expectStatus().isCreated();
    }

    // ─── Método auxiliar ────────────────────────────────────────────────────────

    private void subirImagen(String nombreArchivo) {
        try {
            MultipartBodyBuilder builder = new MultipartBodyBuilder();
            builder.part("image", new FileSystemResource(
                    Paths.get("src/test/resources/" + nombreArchivo).toFile()));
            builder.part("paciente", paciente);

            testClient.post().uri("/imagen")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(BodyInserters.fromMultipartData(builder.build()))
                    .exchange()
                    .expectStatus().isOk();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ─── Tests ──────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Subir imagen de paciente y comprobar que aparece en su listado")
    void subirImagen_apareceSEnListadoDePaciente() {
        subirImagen("healthy.png");

        FluxExchangeResult<Imagen> result = testClient.get()
                .uri("/imagen/paciente/" + paciente.getId())
                .exchange()
                .expectStatus().isOk()
                .returnResult(Imagen.class);

        List<Imagen> imagenes = result.getResponseBody().collectList().block();
        assertNotNull(imagenes);
        assertFalse(imagenes.isEmpty(), "El paciente debe tener al menos una imagen");
    }

    @Test
    @DisplayName("Realizar predicción sobre imagen subida — debe devolver resultado")
    void realizarPrediccion_devuelveResultado() {
        subirImagen("healthy.png");

        // Obtenemos la imagen para conocer su ID real
        FluxExchangeResult<Imagen> listResult = testClient.get()
                .uri("/imagen/paciente/" + paciente.getId())
                .exchange()
                .expectStatus().isOk()
                .returnResult(Imagen.class);

        List<Imagen> imagenes = listResult.getResponseBody().collectList().block();
        assertNotNull(imagenes);
        assertFalse(imagenes.isEmpty());

        long imagenId = imagenes.get(0).getId();

        // La predicción debe devolver un string no vacío (puede ser "Cancer" o "No cancer")
        FluxExchangeResult<String> predResult = testClient.get()
                .uri("/imagen/predict/" + imagenId)
                .exchange()
                .expectStatus().isOk()
                .returnResult(String.class);

        String prediccion = predResult.getResponseBody().blockFirst();
        assertNotNull(prediccion);
        assertFalse(prediccion.isBlank(), "La predicción no debe estar vacía");
    }

    @Test
    @DisplayName("Eliminar imagen y comprobar que desaparece del listado")
    void eliminarImagen_noAparaceEnListado() {
        subirImagen("healthy.png");

        // Obtenemos ID de la imagen
        FluxExchangeResult<Imagen> listResult = testClient.get()
                .uri("/imagen/paciente/" + paciente.getId())
                .exchange()
                .expectStatus().isOk()
                .returnResult(Imagen.class);

        List<Imagen> imagenes = listResult.getResponseBody().collectList().block();
        assertNotNull(imagenes);
        assertFalse(imagenes.isEmpty());

        long imagenId = imagenes.get(0).getId();

        // Eliminamos
        testClient.delete().uri("/imagen/" + imagenId)
                .exchange()
                .expectStatus().isNoContent();

        // Verificamos que la lista está vacía
        FluxExchangeResult<Imagen> afterDelete = testClient.get()
                .uri("/imagen/paciente/" + paciente.getId())
                .exchange()
                .expectStatus().isOk()
                .returnResult(Imagen.class);

        List<Imagen> imagenesPostDelete = afterDelete.getResponseBody().collectList().block();
        assertNotNull(imagenesPostDelete);
        assertTrue(imagenesPostDelete.isEmpty(), "La lista de imágenes debe estar vacía tras el borrado");
    }
}
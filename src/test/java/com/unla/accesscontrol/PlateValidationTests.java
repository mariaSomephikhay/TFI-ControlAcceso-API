package com.unla.accesscontrol;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.unla.accesscontrol.controller.CarPlateController;
import com.unla.accesscontrol.repository.CarRepository;
import com.unla.accesscontrol.service.CameraCaptureService;
import com.unla.accesscontrol.service.CarService;
import com.unla.accesscontrol.service.PlateValidationService;
import com.unla.accesscontrol.service.PlateValidationService.CaptureException;
import com.unla.accesscontrol.service.PlateValidationService.UnknownReaderException;
import com.unla.accesscontrol.service.TextRecognitionService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

class PlateValidationTests {
    private CameraCaptureService camera;
    private TextRecognitionService ocr;
    private CarRepository cars;
    private PlateValidationService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        camera = mock(CameraCaptureService.class);
        ocr = mock(TextRecognitionService.class);
        cars = mock(CarRepository.class);
        service = new PlateValidationService(camera, ocr, cars);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new CarPlateController(mock(CarService.class), service))
                .setValidator(validator).build();
        when(camera.captureFor("sensor-1")).thenReturn(new byte[] { 1, 2, 3 });
    }

    @Test
    void authorizesCurrentAndPreviousArgentineFormats() throws Exception {
        when(cars.existsByLicensePlate("AA123BB")).thenReturn(true);
        when(cars.existsByLicensePlate("ABC123")).thenReturn(true);
        when(ocr.recognize(any())).thenReturn("MERCOSUR AA-123-BB");
        assertTrue(service.validate("sensor-1"));
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"tx-1\",\"lector\":\"sensor-1\"}"))
                .andExpect(status().isOk());

        when(ocr.recognize(any())).thenReturn("ABC 123");
        assertTrue(service.validate("sensor-1"));
    }

    @Test
    void rejectsUnlistedAndUnreadablePlates() throws Exception {
        when(ocr.recognize(any())).thenReturn("ZZ 999 ZZ");
        assertFalse(service.validate("sensor-1"));
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"tx-2\",\"lector\":\"sensor-1\"}"))
                .andExpect(status().isUnauthorized());

        when(ocr.recognize(any())).thenReturn("sin patente visible");
        assertFalse(service.validate("sensor-1"));
    }

    @Test
    void rejectsInvalidRequestAndUnknownReader() throws Exception {
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\" \",\"lector\":\"sensor-1\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"tx-3\",\"lector\":\"\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(camera, ocr);

        when(camera.captureFor("missing")).thenThrow(new UnknownReaderException());
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"tx-4\",\"lector\":\"missing\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsCaptureAndOcrFailures() throws Exception {
        when(camera.captureFor("sensor-1")).thenThrow(new CaptureException());
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"tx-5\",\"lector\":\"sensor-1\"}"))
                .andExpect(status().isServiceUnavailable());

        doReturn(new byte[] { 1 }).when(camera).captureFor("sensor-1");
        when(ocr.recognize(any())).thenThrow(new CaptureException());
        mvc.perform(post("/car-plates/validate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"tx-6\",\"lector\":\"sensor-1\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void cameraCaptureReadsSpringProperties() {
        CameraCaptureService source = new CameraCaptureService(new MockEnvironment()
                .withProperty("camera.lector-1.rtsp-url", "rtsp://camera/test"));
        org.junit.jupiter.api.Assertions.assertEquals("rtsp://camera/test", source.urlFor("lector-1"));
        assertThrows(UnknownReaderException.class, () -> source.urlFor("missing"));
        assertThrows(CaptureException.class, () -> new CameraCaptureService(new MockEnvironment()).urlFor("lector-1"));
    }

    @Test
    void javaCvCapturesImageWithoutFfmpegExecutable() throws Exception {
        Path image = Files.createTempFile("patente-test-", ".jpg");
        try {
            ImageIO.write(new BufferedImage(100, 40, BufferedImage.TYPE_INT_RGB), "jpg", image.toFile());
            MockEnvironment environment = new MockEnvironment();
            CameraCaptureService frameCapture = new CameraCaptureService(environment);
            try {
                byte[] captured = frameCapture.capture(image.toString());
                assertNotNull(ImageIO.read(new ByteArrayInputStream(captured)));
            } finally {
                frameCapture.stop();
            }
        } finally {
            Files.deleteIfExists(image);
        }
    }

    @Test
    void savesTimestampedTestCaptureWhenEnabled(@TempDir Path directory) throws Exception {
        Path image = Files.createTempFile("patente-test-", ".jpg");
        try {
            ImageIO.write(new BufferedImage(100, 40, BufferedImage.TYPE_INT_RGB), "jpg", image.toFile());
            MockEnvironment environment = new MockEnvironment()
                    .withProperty("patente.guardar-capturas", "true")
                    .withProperty("patente.capturas-dir", directory.toString());
            CameraCaptureService frameCapture = new CameraCaptureService(environment);
            try {
                frameCapture.capture(image.toString());
            } finally {
                frameCapture.stop();
            }
            try (var files = Files.list(directory)) {
                Path saved = files.findFirst().orElseThrow();
                assertTrue(saved.getFileName().toString()
                        .matches("patente_[0-9]{8}_[0-9]{6}_[0-9]{3}_[a-f0-9-]+\\.jpg"));
                assertNotNull(ImageIO.read(saved.toFile()));
            }
        } finally {
            Files.deleteIfExists(image);
        }
    }
}

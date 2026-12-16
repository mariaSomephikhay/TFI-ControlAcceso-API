package com.unla.accesscontrol.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.unla.accesscontrol.service.PlateValidationService.CaptureException;
import com.unla.accesscontrol.service.PlateValidationService.UnknownReaderException;

import jakarta.annotation.PreDestroy;

@Service
public class CameraCaptureService {
    private static final Logger logger = LoggerFactory.getLogger(CameraCaptureService.class);
    private static final Map<String, String> LECTORES = Map.of(
            "lector-1", "camera.lector-1.rtsp-url");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");
    private static final int TIMEOUT_MILLIS = 10_000;
    private static final int WAIT_SECONDS = 15;
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;
    private static final AtomicInteger WORKER_ID = new AtomicInteger();

    private final Environment environment;
    private final ConcurrentHashMap<String, CameraWorker> workers = new ConcurrentHashMap<>();

    public CameraCaptureService(Environment environment) {
        this.environment = environment;
        avutil.av_log_set_level(avutil.AV_LOG_ERROR);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void connectConfiguredCameras() {
        LECTORES.values().stream()
                .map(environment::getProperty)
                .filter(url -> url != null && !url.isBlank())
                .forEach(this::workerFor);
    }

    public byte[] captureFor(String lector) {
        return capture(urlFor(lector));
    }

    public String urlFor(String lector) {
        String variable = LECTORES.get(lector);
        if (variable == null) {
            throw new UnknownReaderException();
        }
        String url = environment.getProperty(variable);
        if (url == null || url.isBlank()) {
            throw new CaptureException();
        }
        return url;
    }

    public byte[] capture(String rtspUrl) {
        CameraWorker worker = workerFor(rtspUrl);
        CompletableFuture<CapturedFrame> request = new CompletableFuture<>();
        worker.pending.add(request);
        try {
            CapturedFrame frame = request.get(WAIT_SECONDS, TimeUnit.SECONDS);
            saveTestCapture(frame.jpeg(), frame.capturedAt());
            return frame.jpeg();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CaptureException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new CaptureException(e);
        } finally {
            worker.pending.remove(request);
        }
    }

    @PreDestroy
    public void stop() {
        workers.values().forEach(CameraWorker::stop);
    }

    private CameraWorker workerFor(String url) {
        return workers.computeIfAbsent(url, key -> {
            CameraWorker worker = new CameraWorker(key);
            worker.start();
            return worker;
        });
    }

    private static CapturedFrame toJpeg(Frame frame, LocalDateTime capturedAt,
            Java2DFrameConverter converter) throws IOException {
        BufferedImage image = converter.convert(frame);
        if (image == null) {
            throw new IOException("No se pudo convertir el fotograma");
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpg", output)) {
            throw new IOException("No se pudo convertir el fotograma a JPEG");
        }
        if (output.size() == 0 || output.size() > MAX_IMAGE_BYTES) {
            throw new IOException("Imagen vacía o demasiado grande");
        }
        return new CapturedFrame(output.toByteArray(), capturedAt);
    }

    private void saveTestCapture(byte[] jpeg, LocalDateTime capturedAt) {
        if (!environment.getProperty("patente.guardar-capturas", Boolean.class, false)) {
            return;
        }
        try {
            Path directory = Path.of(environment.getProperty("patente.capturas-dir", "target/capturas"));
            Files.createDirectories(directory);
            String name = "patente_" + FILE_TIME.format(capturedAt) + "_" + UUID.randomUUID() + ".jpg";
            Path file = directory.resolve(name);
            Files.write(file, jpeg, StandardOpenOption.CREATE_NEW);
            logger.info("Captura de prueba guardada en {}", file.toAbsolutePath());
        } catch (IOException | RuntimeException e) {
            logger.warn("No se pudo guardar la captura de prueba: {}", e.getMessage());
        }
    }

    private record CapturedFrame(byte[] jpeg, LocalDateTime capturedAt) {
    }

    private final class CameraWorker implements Runnable {
        private final String url;
        private final ConcurrentLinkedQueue<CompletableFuture<CapturedFrame>> pending = new ConcurrentLinkedQueue<>();
        private volatile boolean running = true;
        private Thread thread;

        private CameraWorker(String url) {
            this.url = url;
        }

        private void start() {
            thread = new Thread(this, "patente-rtsp-" + WORKER_ID.incrementAndGet());
            thread.setDaemon(true);
            thread.start();
        }

        private void stop() {
            running = false;
            thread.interrupt();
            failPending();
        }

        @Override
        public void run() {
            Java2DFrameConverter converter = new Java2DFrameConverter();
            while (running) {
                try (FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(url)) {
                    grabber.setOption("rtsp_transport", "tcp");
                    grabber.setTimeout(TIMEOUT_MILLIS);
                    grabber.start();
                    logger.info("Conexión RTSP lista para capturar");
                    while (running) {
                        Frame frame = grabber.grabImage();
                        if (frame == null) {
                            throw new IOException("El stream RTSP terminó");
                        }
                        if (!pending.isEmpty()) {
                            List<CompletableFuture<CapturedFrame>> requests = new ArrayList<>();
                            CompletableFuture<CapturedFrame> request;
                            while ((request = pending.poll()) != null) {
                                requests.add(request);
                            }
                            if (!requests.isEmpty()) {
                                try {
                                    CapturedFrame captured = toJpeg(frame, LocalDateTime.now(), converter);
                                    requests.forEach(waiter -> waiter.complete(captured));
                                } catch (IOException e) {
                                    requests.forEach(waiter -> waiter.completeExceptionally(new CaptureException(e)));
                                }
                            }
                        }
                    }
                } catch (Exception | LinkageError e) {
                    if (running) {
                        logger.warn("Conexión RTSP interrumpida; se reintentará ({})",
                                e.getClass().getSimpleName());
                        try {
                            Thread.sleep(2_000);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
            }
            failPending();
        }

        private void failPending() {
            CompletableFuture<CapturedFrame> request;
            while ((request = pending.poll()) != null) {
                request.completeExceptionally(new CaptureException());
            }
        }
    }
}

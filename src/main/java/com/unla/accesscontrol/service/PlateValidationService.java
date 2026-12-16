package com.unla.accesscontrol.service;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.unla.accesscontrol.repository.CarRepository;

@Service
public class PlateValidationService {
    private static final Pattern PATENTE = Pattern.compile(
            "(?<![A-Z0-9])(?:[A-Z]{2}[\\s-]*[0-9]{3}[\\s-]*[A-Z]{2}|[A-Z]{3}[\\s-]*[0-9]{3})(?![A-Z0-9])");
    private final CameraCaptureService cameraCapture;
    private final TextRecognitionService textRecognition;
    private final CarRepository cars;

    public PlateValidationService(CameraCaptureService cameraCapture, TextRecognitionService textRecognition,
            CarRepository cars) {
        this.cameraCapture = cameraCapture;
        this.textRecognition = textRecognition;
        this.cars = cars;
    }

    public boolean validate(String reader) {
        byte[] image = cameraCapture.captureFor(reader);
        String text = textRecognition.recognize(image);
        Matcher matcher = PATENTE.matcher(text.toUpperCase(Locale.ROOT));
        while (matcher.find()) {
            if (cars.existsByLicensePlate(normalize(matcher.group()))) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return value.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    public static class UnknownReaderException extends RuntimeException {
    }

    public static class CaptureException extends RuntimeException {
        public CaptureException() {
        }

        public CaptureException(Throwable cause) {
            super(cause);
        }
    }
}

package vn.fisca.pdfmaker.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * D23: latency of the conversion workflow-module makes today, for comparison
 * with pdf-maker (development only). Every request is the only call
 * {@code GotenbergPdfConverter} makes: {@code POST /forms/libreoffice/convert}
 * with the file and no option, as {@code tools/export-gotenberg-reference.ps1}.
 * Latency is one request as the caller sees it, upload and download included.
 */
final class GotenbergBenchmark {

    private static final Duration TIMEOUT = Duration.ofSeconds(120);

    private GotenbergBenchmark() {
    }

    /**
     * After one untimed sequential conversion of every file, converts every
     * file {@code rounds} times with {@code parallelism} requests in flight,
     * in the same order and with the same statistics as
     * {@link RenderResourceProfile#fits}.
     */
    static RenderResourceProfile.Child measure(URI gotenberg, List<Path> files, int parallelism, int rounds)
            throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        URI convert = gotenberg.resolve("/forms/libreoffice/convert");
        List<byte[]> contents = new ArrayList<>();

        for (Path file : files) {
            contents.add(Files.readAllBytes(file));
            convert(client, convert, file, contents.get(contents.size() - 1));
        }

        ExecutorService pool = Executors.newFixedThreadPool(parallelism);
        long start = System.nanoTime();
        List<Future<Double>> running = new ArrayList<>();
        List<Double> latencies = new ArrayList<>();

        try {
            for (int round = 0; round < rounds; round++) {
                for (int index = 0; index < files.size(); index++) {
                    Path file = files.get(index);
                    byte[] content = contents.get(index);
                    running.add(pool.submit(() -> {
                        long before = System.nanoTime();
                        convert(client, convert, file, content);
                        return (System.nanoTime() - before) / 1e6;
                    }));
                }
            }

            for (Future<Double> request : running) {
                latencies.add(request.get());
            }
        } catch (ExecutionException failure) {
            throw new IllegalStateException("Gotenberg conversion failed", failure.getCause());
        } finally {
            pool.shutdownNow();
        }

        long millis = (System.nanoTime() - start) / 1_000_000;
        latencies.sort(null);

        return new RenderResourceProfile.Child(true, latencies.size(), millis,
                Math.round(RenderResourceProfile.percentile(latencies, 0.50)),
                Math.round(RenderResourceProfile.percentile(latencies, 0.95)),
                Math.round(latencies.get(latencies.size() - 1)));
    }

    /** Gotenberg's version, from {@code GET /version}, or "unknown". */
    static String version(URI gotenberg) {
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(gotenberg.resolve("/version")).timeout(Duration.ofSeconds(10)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 ? response.body().strip() : "unknown";
        } catch (IOException failure) {
            return "unknown";
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            return "unknown";
        }
    }

    private static void convert(HttpClient client, URI convert, Path file, byte[] content)
            throws IOException, InterruptedException {
        String boundary = "fisca-" + UUID.randomUUID();
        String name = file.getFileName().toString();
        // Gotenberg only needs the extension; an ASCII name keeps the multipart header simple.
        String upload = "input" + name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT);
        ByteArrayOutputStream body = new ByteArrayOutputStream(content.length + 256);
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\""
                + upload + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(content);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        HttpRequest request = HttpRequest.newBuilder(convert)
                .timeout(TIMEOUT)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

        if (response.statusCode() != 200 || response.body().length < 5
                || !new String(response.body(), 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw new IOException("Gotenberg answered " + response.statusCode() + " for " + name);
        }
    }
}

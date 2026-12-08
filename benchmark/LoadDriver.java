import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Reproducible load driver for MPP Guard.
 *
 * <p>Single-file Java 21 source so it needs no build step and no dependencies:
 *
 * <pre>
 *   java benchmark/LoadDriver.java --mode=create --requests=500 --concurrency=16
 *   java benchmark/LoadDriver.java --mode=replay --requests=1000 --concurrency=8
 * </pre>
 *
 * <p>It reports wall-clock throughput, average and p50/p95/p99 latency, and the
 * error rate. It measures against a running instance; it does not fabricate
 * numbers and it does not run in CI.
 *
 * <p>Options: {@code --url}, {@code --requests}, {@code --concurrency},
 * {@code --mode=create|replay}, {@code --scenario}, {@code --protocol},
 * {@code --amount}, {@code --currency}.
 */
public final class LoadDriver {

    private static final String DEFAULT_URL = "http://localhost:8080";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    public static void main(String[] args) throws Exception {
        Map<String, String> options = parseOptions(args);

        String baseUrl = options.getOrDefault("url", DEFAULT_URL);
        int requests = Integer.parseInt(options.getOrDefault("requests", "500"));
        int concurrency = Integer.parseInt(options.getOrDefault("concurrency", "16"));
        String mode = options.getOrDefault("mode", "create");
        String protocol = options.getOrDefault("protocol", "simulated");
        String scenario = options.get("scenario");
        long amount = Long.parseLong(options.getOrDefault("amount", "1000"));
        String currency = options.getOrDefault("currency", "USD");

        if (requests <= 0 || concurrency <= 0) {
            throw new IllegalArgumentException("--requests and --concurrency must be positive");
        }

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        String endpoint = baseUrl + "/api/v1/payment-operations";
        String payload = "{\"amount\":" + amount + ",\"currency\":\"" + currency
                + "\",\"protocol\":\"" + protocol + "\"}";

        String baseKey = mode.equals("replay")
                ? "bench-replay-" + UUID.randomUUID()
                : null;

        if ("replay".equals(mode)) {
            // Warm the operation so every measured request is a true replay.
            HttpResponse<String> priming = send(client, endpoint, payload, baseKey, scenario);
            if (priming.statusCode() != 201 && priming.statusCode() != 200) {
                System.err.println("Replay benchmark could not create its base operation: "
                        + priming.statusCode() + " " + priming.body());
                System.exit(1);
            }
        }

        // Warm-up: JIT, connection pool and Tomcat threads.
        for (int i = 0; i < Math.min(50, requests); i++) {
            send(client, endpoint, payload, keyFor(mode, baseKey, i), scenario);
        }

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<Future<Long>> futures = new ArrayList<>(requests);
        long[] statuses = new long[6];

        long started = System.nanoTime();
        for (int i = 0; i < requests; i++) {
            final int index = i;
            futures.add(pool.submit(() -> {
                String key = keyFor(mode, baseKey, index);
                long begin = System.nanoTime();
                HttpResponse<String> response = send(client, endpoint, payload, key, scenario);
                long elapsedNanos = System.nanoTime() - begin;
                int bucket = response.statusCode() / 100;
                if (bucket >= 0 && bucket < statuses.length) {
                    synchronized (statuses) {
                        statuses[bucket]++;
                    }
                }
                return elapsedNanos;
            }));
        }

        long[] latenciesMicros = new long[requests];
        int errors = 0;
        for (int i = 0; i < requests; i++) {
            latenciesMicros[i] = futures.get(i).get() / 1_000L;
        }
        long elapsedNanos = System.nanoTime() - started;
        pool.shutdown();

        errors = requests - (int) statuses[2];
        Arrays.sort(latenciesMicros);

        double elapsedSeconds = elapsedNanos / 1_000_000_000.0;
        double throughput = requests / elapsedSeconds;

        System.out.printf("mode=%s protocol=%s scenario=%s requests=%d concurrency=%d%n",
                mode, protocol, scenario == null ? "none" : scenario, requests, concurrency);
        System.out.printf("duration_ms=%.1f throughput_rps=%.1f errors=%d error_rate=%.4f%n",
                elapsedSeconds * 1000.0, throughput, errors, errors / (double) requests);
        System.out.printf("latency_ms avg=%.2f p50=%.2f p95=%.2f p99=%.2f max=%.2f%n",
                average(latenciesMicros) / 1000.0,
                percentile(latenciesMicros, 0.50) / 1000.0,
                percentile(latenciesMicros, 0.95) / 1000.0,
                percentile(latenciesMicros, 0.99) / 1000.0,
                latenciesMicros[latenciesMicros.length - 1] / 1000.0);
    }

    private static String keyFor(String mode, String baseKey, int index) {
        return "replay".equals(mode) ? baseKey : "bench-" + UUID.randomUUID();
    }

    private static HttpResponse<String> send(
            HttpClient client, String endpoint, String payload, String idempotencyKey, String scenario)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header(IDEMPOTENCY_HEADER, idempotencyKey)
                .POST(HttpRequest.BodyPublishers.ofString(payload));
        if (scenario != null && !scenario.isBlank()) {
            builder.header("X-Simulation-Scenario", scenario);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static double average(long[] values) {
        long total = 0;
        for (long value : values) {
            total += value;
        }
        return total / (double) values.length;
    }

    private static double percentile(long[] sorted, double quantile) {
        if (sorted.length == 0) {
            return 0;
        }
        int index = (int) Math.ceil(quantile * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, index))];
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> options = new HashMap<>();
        for (String arg : args) {
            if (!arg.startsWith("--")) {
                continue;
            }
            int separator = arg.indexOf('=');
            if (separator < 0) {
                options.put(arg.substring(2), "true");
            } else {
                options.put(arg.substring(2, separator), arg.substring(separator + 1));
            }
        }
        return options;
    }
}

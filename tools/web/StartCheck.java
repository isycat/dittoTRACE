import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Opens the page's directory in a headless browser and fails unless dittoTRACE starts: java StartCheck.java SITE WORK.
 * The page is served in a directory, as the ditto apps are, so an address that leads out of it fails the check. It has started once it has
 * drawn and has its fonts. An uncaught error, or a file that isn't there, fails it. The browser is Chrome, Chromium or Edge in a throwaway
 * profile in WORK, and DITTOTRACE_BROWSER names another. WORK keeps started.png.
 */
public class StartCheck {
    static final long LIMIT_SECONDS = 180;
    static final String DIRECTORY = "/trace/";
    static final List<String> FONTS = List.of("ditto-fonts/roboto-flex.ttf", "ditto-fonts/jetbrains-mono.ttf");
    static final Map<String, String> TYPES = Map.of("html", "text/html", "mjs", "text/javascript", "js", "text/javascript", "wasm", "application/wasm", "ttf", "font/ttf");

    static final Set<String> served = ConcurrentHashMap.newKeySet();
    static final CompletableFuture<String> failed = new CompletableFuture<>();

    static WebSocket socket;
    static final AtomicInteger ids = new AtomicInteger();
    static final Map<Integer, CompletableFuture<String>> pending = new ConcurrentHashMap<>();

    public static void main(String[] args) throws Exception {
        Path site = Path.of(args[0]).toRealPath();
        Path work = Files.createDirectories(Path.of(args[1]));
        Path profile = Files.createTempDirectory(work, "profile-");
        HttpServer server = serve(site);
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + DIRECTORY;
        Process browser = new ProcessBuilder(command(profile)).redirectErrorStream(true).redirectOutput(work.resolve("browser.log").toFile()).start();
        String failure;
        try {
            failure = CompletableFuture.supplyAsync(() -> open(url, browser, profile, work)).get(LIMIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            failure = "it did not draw and fetch its fonts in " + LIMIT_SECONDS + " s. It fetched " + served;
        } finally {
            stop(browser);
            server.stop(0);
            delete(profile);
        }
        System.out.println(failure == null ? "START CHECK OK: " + site : "START CHECK FAILED: " + failure);
        System.exit(failure == null ? 0 : 1);
    }

    /** Opens the page: null once it has started, or what stopped it. */
    static String open(String url, Process browser, Path profile, Path work) {
        try {
            Path portFile = profile.resolve("DevToolsActivePort");
            while (!Files.exists(portFile) || Files.readAllLines(portFile).isEmpty()) {
                if (!browser.isAlive()) return "the browser stopped at once: " + Files.readString(work.resolve("browser.log"));
                Thread.sleep(50);
            }
            connect(Integer.parseInt(Files.readAllLines(portFile).getFirst()));
            send("Runtime.enable", "{}");
            send("Page.enable", "{}");
            send("Page.navigate", "{\"url\":\"" + url + "\"}");
            boolean drawn = false;
            while (!failed.isDone() && !(drawn && FONTS.stream().allMatch(font -> served.contains(DIRECTORY + font)))) {
                Thread.sleep(200);
                byte[] picture = picture();
                if (picture == null) continue;
                Files.write(work.resolve("started.png"), picture);
                drawn = drawn(ImageIO.read(new ByteArrayInputStream(picture)));
            }
            // What fails right after the first picture counts too.
            if (!failed.isDone()) Thread.sleep(3000);
            byte[] last = picture();
            if (last != null) Files.write(work.resolve("started.png"), last);
            return failed.getNow(null);
        } catch (Exception e) {
            return "the check could not run: " + e;
        }
    }

    static byte[] picture() throws Exception {
        Matcher data = Pattern.compile("\"data\":\"([^\"]+)\"").matcher(send("Page.captureScreenshot", "{\"format\":\"png\"}"));
        return data.find() ? Base64.getDecoder().decode(data.group(1)) : null;
    }

    /** Whether anything is on the page: before the program draws, it is of one colour. */
    static boolean drawn(BufferedImage image) {
        int background = image.getRGB(0, 0);
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) if (image.getRGB(x, y) != background) return true;
        return false;
    }

    static void heard(String message) {
        Matcher answer = Pattern.compile("^\\{\"id\":(\\d+)").matcher(message);
        if (answer.find()) {
            CompletableFuture<String> waiting = pending.remove(Integer.parseInt(answer.group(1)));
            if (waiting != null) waiting.complete(message);
        } else if (message.contains("\"Runtime.exceptionThrown\"")) {
            Matcher said = Pattern.compile("\"description\":\"((?:[^\"\\\\]|\\\\.)*+)\"").matcher(message);
            failed.complete(said.find() ? said.group(1).replace("\\n", "\n").replace("\\\"", "\"") : message);
        }
    }

    static void connect(int port) throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        Matcher page = null;
        while (page == null || !page.find()) {
            Thread.sleep(100);
            var request = java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/json/list")).build();
            page = Pattern.compile("\"webSocketDebuggerUrl\": \"(ws://[^\"]+/page/[^\"]+)\"").matcher(http.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).body());
        }
        StringBuilder held = new StringBuilder();
        socket = http.newWebSocketBuilder().buildAsync(URI.create(page.group(1)), new WebSocket.Listener() {
            public CompletionStage<?> onText(WebSocket from, CharSequence data, boolean last) {
                held.append(data);
                if (last) {
                    heard(held.toString());
                    held.setLength(0);
                }
                from.request(1);
                return null;
            }
        }).get();
    }

    static String send(String method, String params) throws Exception {
        int id = ids.incrementAndGet();
        CompletableFuture<String> answer = new CompletableFuture<>();
        pending.put(id, answer);
        socket.sendText("{\"id\":" + id + ",\"method\":\"" + method + "\",\"params\":" + params + "}", true).get();
        return answer.get(60, TimeUnit.SECONDS);
    }

    static HttpServer serve(Path site) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                served.add(path);
                String name = path.equals(DIRECTORY) ? "index.html" : path.startsWith(DIRECTORY) ? path.substring(DIRECTORY.length()) : null;
                Path file = name == null ? null : site.resolve(name).normalize();
                if (file == null || !file.startsWith(site) || !Files.isRegularFile(file)) {
                    // Browsers ask for this by themselves.
                    if (!path.equals("/favicon.ico")) failed.complete("the page asked for " + path + ", which isn't there");
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", TYPES.getOrDefault(name.substring(name.lastIndexOf('.') + 1), "application/octet-stream"));
                exchange.sendResponseHeaders(200, Files.size(file));
                Files.copy(file, exchange.getResponseBody());
            }
        });
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        return server;
    }

    static List<String> command(Path profile) {
        List<String> command = new ArrayList<>(List.of(browser(), "--headless=new", "--incognito", "--disable-sync", "--no-first-run",
            "--no-default-browser-check", "--remote-debugging-port=0", "--user-data-dir=" + profile.toAbsolutePath(), "--window-size=1280,900",
            // WebGPU drawn by the browser itself, the same on every machine.
            "--enable-unsafe-webgpu", "--use-webgpu-adapter=swiftshader", "--enable-unsafe-swiftshader"));
        // Chrome refuses its sandbox to root, which is who a container runs as.
        if ("root".equals(System.getProperty("user.name"))) command.add("--no-sandbox");
        command.add("about:blank");
        return command;
    }

    static String browser() {
        String named = System.getenv("DITTOTRACE_BROWSER");
        if (named != null) return named;
        for (String directory : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator))
            for (String name : List.of("google-chrome", "chromium", "chromium-browser", "microsoft-edge"))
                if (Files.isExecutable(Path.of(directory, name))) return Path.of(directory, name).toString();
        throw new IllegalStateException("There is no Chrome, Chromium or Edge: DITTOTRACE_BROWSER names one");
    }

    static void stop(Process browser) {
        List<ProcessHandle> all = Stream.concat(browser.descendants(), Stream.of(browser.toHandle())).toList();
        all.forEach(ProcessHandle::destroyForcibly);
        for (ProcessHandle process : all) process.onExit().orTimeout(10, TimeUnit.SECONDS).exceptionally(e -> process).join();
    }

    static void delete(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
        }
    }
}

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.kotlin.dsl.support.serviceOf
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.GZIPOutputStream

// Hosting the page on Firebase Hosting through Hosting's own API, as every ditto app does. Its one tool is the gcloud on the machine, which
// hands these tasks an access token. Where the page goes is kept out of git, in hosting.local.properties (googleProject=, hostingSite=).
//   gradlew hostingSetup       adds Firebase and the Hosting site to the project (once, again is harmless)
//   gradlew hostedStartCheck   builds the site in build/hosted and opens it in a headless browser
//   gradlew deployApp          does that and then deploys it. With -Phosted=ready it deploys what lies in build/hosted.

/** Where this checkout deploys: hosting.local.properties, or -P properties of the same names. */
val deployment = Properties().apply { rootDir.resolve("hosting.local.properties").takeIf { it.isFile }?.reader()?.use(::load) }

fun deployed(name: String): String =
    providers.gradleProperty(name).orNull ?: deployment.getProperty(name) ?: error("Say $name= in hosting.local.properties")

fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

/** The signed-in gcloud's access token: gcloud on the PATH, or -Pgcloud=<its path>. */
fun accessToken(): String {
    val gcloud = providers.gradleProperty("gcloud").orNull ?: "gcloud"
    val windows = System.getProperty("os.name").startsWith("Windows")
    val command = if (windows) listOf("cmd.exe", "/c", gcloud, "auth", "print-access-token") else listOf(gcloud, "auth", "print-access-token")
    val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    val token = process.inputStream.bufferedReader().readText().trim()
    check(process.waitFor() == 0 && token.isNotEmpty()) { "gcloud gave no access token: sign in with `gcloud auth login`" }
    return token
}

/** Google's APIs as the signed-in owner, their use counted against [project]. */
class Google(private val project: String) {
    private val token = accessToken()
    private val http = HttpClient.newHttpClient()

    fun call(method: String, url: String, json: Any? = null, body: ByteArray? = null, allow: Set<Int> = emptySet()): Map<*, *> {
        val content = body ?: json?.let { JsonOutput.toJson(it).toByteArray() }
        val request = HttpRequest.newBuilder(URI(url))
            .header("Authorization", "Bearer $token")
            .header("x-goog-user-project", project)
            .header("Content-Type", if (body != null) "application/octet-stream" else "application/json")
            .method(method, content?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody())
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() in 200..299 || response.statusCode() in allow) {
            "$method $url failed (${response.statusCode()}): ${response.body()}"
        }
        return response.body().takeIf { it.isNotBlank() }?.let { JsonSlurper().parseText(it) as? Map<*, *> }.orEmpty()
    }

    /** Waits for the long-running [operation] (a name, or the response that started it) to finish. */
    fun await(api: String, operation: Map<*, *>) {
        var state = operation
        while (state["done"] != true) {
            Thread.sleep(2000)
            state = call("GET", "$api/${operation["name"]}")
        }
        check(state["error"] == null) { "${operation["name"]} failed: ${state["error"]}" }
    }
}

val firebase = "https://firebase.googleapis.com/v1beta1"
val hostingApi = "https://firebasehosting.googleapis.com/v1beta1"

tasks.register("hostingSetup") {
    description = "Adds Firebase and the Hosting site to the project"
    group = "hosting"
    notCompatibleWithConfigurationCache("Calls Google's APIs as the signed-in owner")
    doLast {
        val project = deployed("googleProject")
        val site = deployed("hostingSite")
        val google = Google(project)
        val services = listOf("firebase.googleapis.com", "firebasehosting.googleapis.com")
        google.await(
            "https://serviceusage.googleapis.com/v1",
            google.call("POST", "https://serviceusage.googleapis.com/v1/projects/$project/services:batchEnable", mapOf("serviceIds" to services)),
        )
        // Already a Firebase project, or already its site, is fine: 409 says so.
        if (google.call("GET", "$firebase/projects/$project", allow = setOf(403, 404))["projectId"] == null) {
            google.await(firebase, google.call("POST", "$firebase/projects/$project:addFirebase", emptyMap<String, Any>()))
        }
        google.call("POST", "$hostingApi/projects/$project/sites?siteId=$site", emptyMap<String, Any>(), allow = setOf(409))
        logger.lifecycle("https://$site.web.app is ready to deploy to")
    }
}

// The site as it's hosted, in build/hosted: :dittotrace-desktop:page with each .wasm named by its content (the modules that
// fetch it say so), so browsers keep it for good and a new build is a new name. It's unlisted: its page and robots.txt
// ask search engines to leave it be, as the hosting headers do.
val web = evaluationDependsOn(":dittotrace-desktop")
val hostedSite by tasks.registering(Sync::class) {
    description = "Builds the site for hosting into build/hosted"
    group = "hosting"
    notCompatibleWithConfigurationCache("Renames with the build script's own functions")
    from(web.tasks.named("page"))
    into(layout.buildDirectory.dir("hosted"))
    doLast {
        val folder = destinationDir
        val names = folder.listFiles().orEmpty().filter { it.extension == "wasm" }.associate { wasm ->
            val named = "${wasm.nameWithoutExtension}.${sha256(wasm.readBytes()).take(16)}.wasm"
            check(wasm.renameTo(folder.resolve(named))) { "Couldn't rename $wasm" }
            wasm.name to named
        }
        val modules = folder.listFiles().orEmpty().filter { it.extension == "mjs" }
        modules.forEach { module ->
            val text = module.readText()
            val renamed = names.entries.fold(text) { acc, (old, new) -> acc.replace(Regex("""(?<![\w.-])${Regex.escape(old)}"""), new) }
            if (renamed != text) module.writeText(renamed)
        }
        val unfetched = names.filterValues { new -> modules.none { new in it.readText() } }.keys
        check(unfetched.isEmpty()) { "No module fetches $unfetched by name: the hosted site would miss it" }
        val page = folder.resolve("index.html")
        val meta = "<meta charset=\"utf-8\">"
        check(meta in page.readText()) { "The page has no $meta to put robots' after" }
        page.writeText(page.readText().replaceFirst(meta, "$meta\n  <meta name=\"robots\" content=\"noindex, nofollow\">"))
        folder.resolve("robots.txt").writeText("User-agent: *\nDisallow: /\n")
    }
}

// The hosted copy opened in a headless browser before it is deployed: a site that doesn't start never goes out.
val hostedStartCheck by tasks.registering(Exec::class) {
    description = "Opens build/hosted in a headless browser and fails unless the app starts"
    group = "hosting"
    if (providers.gradleProperty("hosted").orNull != "ready") dependsOn(hostedSite)
    val java = serviceOf<JavaToolchainService>().launcherFor {
        languageVersion.set(JavaLanguageVersion.of(project.the<VersionCatalogsExtension>().named("libs").findVersion("jdk").get().requiredVersion.toInt()))
    }
    executable = java.get().executablePath.asFile.absolutePath
    args(
        file("tools/web/StartCheck.java"),
        layout.buildDirectory.dir("hosted").get().asFile,
        layout.buildDirectory.dir("start-check").get().asFile,
    )
}

/** How the site is served: the page and modules asked about on every load, each content-named .wasm kept for good. */
val servedAs = mapOf(
    "headers" to listOf(
        mapOf("glob" to "**", "headers" to mapOf("Cache-Control" to "no-cache", "X-Robots-Tag" to "noindex, nofollow")),
        mapOf("glob" to "**/*.mjs", "headers" to mapOf("Content-Type" to "text/javascript")),
        mapOf("glob" to "**/*.wasm", "headers" to mapOf("Cache-Control" to "public, max-age=31536000, immutable", "Content-Type" to "application/wasm")),
    ),
)

fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

tasks.register("deployApp") {
    description = "Builds the site for hosting and deploys it to Firebase Hosting"
    group = "hosting"
    if (providers.gradleProperty("hosted").orNull != "ready") dependsOn(hostedStartCheck)
    notCompatibleWithConfigurationCache("Calls Google's APIs as the signed-in owner")
    doLast {
        val project = deployed("googleProject")
        val site = deployed("hostingSite")
        val google = Google(project)
        val root = layout.buildDirectory.dir("hosted").get().asFile
        // Hosting takes each file gzipped, named by its gzipped bytes' hash, and asks only for those it doesn't hold.
        val files = root.walkTopDown().filter { it.isFile }.associate { file ->
            val zipped = gzip(file.readBytes())
            "/" + file.relativeTo(root).invariantSeparatorsPath to (sha256(zipped) to zipped)
        }
        val version = google.call("POST", "$hostingApi/sites/$site/versions", mapOf("config" to servedAs))["name"] as String
        val populated = google.call("POST", "$hostingApi/$version:populateFiles", mapOf("files" to files.mapValues { it.value.first }))
        val wanted = (populated["uploadRequiredHashes"] as? List<*>).orEmpty().toSet()
        val byHash = files.values.toMap()
        wanted.forEach { hash -> google.call("POST", "${populated["uploadUrl"]}/$hash", body = byHash.getValue(hash as String)) }
        google.call("PATCH", "$hostingApi/$version?update_mask=status", mapOf("status" to "FINALIZED"))
        google.call("POST", "$hostingApi/sites/$site/releases?versionName=$version", emptyMap<String, Any>())
        logger.lifecycle("Deployed ${files.size} files (${wanted.size} new): https://$site.web.app")
    }
}

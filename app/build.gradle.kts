plugins {
	alias(libs.plugins.android.application)
}

// Languages of the app's own translations (the values-* folders in
// src/main/res, English being values). Libraries ship strings for about 85
// languages; only these are packaged. Add a new translation here too;
// LocaleFiltersTest fails when one is missing.
val appLocales = listOf("en", "de", "ru", "uk", "zh", "zh-rTW")

// The Android jars of the layout tests. Gradle fetches and caches them, so
// that no test downloads anything. Each is resolved by itself, as two
// versions of one module do not fit in one configuration.
val robolectricJars = tasks.register<Sync>("robolectricJars") {
	listOf(libs.robolectric.sdk23, libs.robolectric.sdk35).forEach {
		from(configurations.detachedConfiguration(
			dependencies.create(it.get())).setTransitive(false))
	}
	into(layout.buildDirectory.dir("robolectric"))
}

// The asset folders the app lists, see AssetProjectFiles.
val listedAssets = listOf("examples", "libraries", "library-old")

// Writes <folder>.index for each of them: their files, listed once by the
// build, as the app cannot list its assets cheaply. One that a variant does
// not have gets an empty list, so that the app takes a missing one as a fault.
abstract class AssetIndex : DefaultTask() {
	@get:Input
	abstract val folders: ListProperty<String>

	// The assets folders of the variant's source sets.
	@get:InputFiles
	@get:PathSensitive(PathSensitivity.RELATIVE)
	abstract val sources: ConfigurableFileCollection

	@get:OutputDirectory
	abstract val assets: DirectoryProperty

	@TaskAction
	fun write() {
		folders.get().forEach { name ->
			val files = sources.files.map { it.resolve(name) }.flatMap { folder ->
				folder.walk().filter { it.isFile && !it.name.startsWith(".") }
					.map { it.toRelativeString(folder) }.toList()
			}
			assets.file("$name.index").get().asFile
				.writeText(files.distinct().sorted().joinToString("\n"))
		}
	}
}

androidComponents {
	onVariants { variant ->
		val index = tasks.register<AssetIndex>("${variant.name}AssetIndex") {
			folders = listedAssets
			sources.from("src/main/assets", "src/${variant.buildType}/assets")
		}
		variant.sources.assets?.addGeneratedSourceDirectory(index, AssetIndex::assets)
	}
}

android {
	namespace = "de.markusfisch.android.shadereditor"

	compileSdk = 37

	defaultConfig {
		minSdk = 23
		targetSdk = compileSdk

		versionCode = 95
		versionName = "2.37.0"
		testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

		vectorDrawables {
			useSupportLibrary = true
		}
	}

	signingConfigs {
		create("release") {
			keyAlias = System.getenv("ANDROID_KEY_ALIAS")
			keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
			storePassword = System.getenv("ANDROID_STORE_PASSWORD")
			storeFile = System.getenv("ANDROID_KEYFILE")?.let { file(it) }
		}
	}

	buildTypes {
		debug {
			applicationIdSuffix = ".debug.filmprobe"
			// CI gives every build it publishes a version of its own.
			versionNameSuffix = providers.gradleProperty("debugVersionSuffix").orNull
		}

		release {
			isMinifyEnabled = true
			isShrinkResources = true
			signingConfig = signingConfigs["release"]
		}
	}

	androidResources {
		localeFilters += appLocales
	}

	testOptions {
		// Layouts are inflated and measured, see FileRowLayoutTest.
		unitTests.isIncludeAndroidResources = true
		unitTests.all {
			// The screens of every language stand in one JVM; Gradle's
			// 512 MB are too few beside them.
			it.maxHeapSize = "1g"
			// On CI one JVM per physical core, two threads each there. More
			// make every test slower. Locally one, since several builds
			// share a machine there.
			if (providers.environmentVariable("CI").isPresent) {
				it.maxParallelForks =
					maxOf(1, Runtime.getRuntime().availableProcessors() / 2)
			}
			// A failure says why in the log: CI keeps no report.
			it.testLogging {
				// In a run stopped by the job's limit, the tests it hung in
				// are those that started and neither passed nor failed.
				events(org.gradle.api.tasks.testing.logging.TestLogEvent.STARTED,
					org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED,
					org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED,
					org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
				exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
			}
			it.systemProperty("app.locales", appLocales.joinToString(","))
			it.dependsOn(robolectricJars)
			it.systemProperty("robolectric.offline", "true")
			it.systemProperty("robolectric.dependency.dir",
				layout.buildDirectory.dir("robolectric").get().asFile.path)
			// CI shares the tests among machines: "3/3" runs ScreensFitTest,
			// which takes as long as a whole share of the rest and runs in
			// one JVM; "1/3" the classes whose path hashes to the first of
			// the two others. Every class is in exactly one, new ones too.
			// Without it, all of them run.
			providers.gradleProperty("testShard").orNull?.let { shard ->
				val (number, count) = shard.split("/").map(String::toInt)
				require(count > 1 && number in 1..count) {
					"testShard is like 1/3, not $shard"
				}
				it.exclude { file ->
					val name = file.path.substringBefore('$').removeSuffix(".class")
					!file.isDirectory && number != if (name.endsWith("/ScreensFitTest")) {
						count
					} else {
						name.hashCode().mod(count - 1) + 1
					}
				}
			}
		}
	}

	sourceSets {
		// licenses/fonts/<font>.txt ship as assets/fonts/<font>.txt
		getByName("main").assets.directories.add("../licenses")
	}

	packaging {
		// Eclipse's own, in each of JGit's jars.
		resources.excludes += listOf("/about.html", "/plugin.properties")
	}

	buildFeatures {
		buildConfig = true
		viewBinding = true
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
}

dependencies {
	implementation(libs.androidx.appcompat)
	implementation(libs.material)
	implementation(libs.androidx.preference)

	implementation(libs.androidx.camera.core)
	implementation(libs.androidx.camera.camera2)
	implementation(libs.androidx.camera.lifecycle)
	implementation(libs.androidx.core)
	implementation(libs.androidx.lifecycle.process)
	compileOnly(libs.androidx.concurrent.futures)

	debugImplementation(libs.leakcanary.android)
	// Git, from Android 8 on, in debug builds only, as Community is.
	debugImplementation(libs.jgit)
	debugImplementation(libs.jgit.ssh) {
		// JSch of 2018 and what only it needs.
		exclude(group = "com.jcraft")
	}
	debugImplementation(libs.jsch)

	testImplementation(libs.junit)
	testImplementation(libs.robolectric)
	// The server the key signs in to.
	testImplementation(libs.sshd)
	// The jar of Android 6 lacks the classes of javax.microedition.
	testImplementation(libs.opengl.api)
	androidTestImplementation(libs.androidx.test.runner)
}

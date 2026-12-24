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
val listedAssets = listOf("examples", "libraries")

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
			applicationIdSuffix = ".debug"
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
			// A failure says why in the log: CI keeps no report.
			it.testLogging {
				// A run stopped by the job's limit ends with the test it hung in.
				events(org.gradle.api.tasks.testing.logging.TestLogEvent.STARTED,
					org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
				exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
			}
			it.systemProperty("app.locales", appLocales.joinToString(","))
			it.dependsOn(robolectricJars)
			it.systemProperty("robolectric.offline", "true")
			it.systemProperty("robolectric.dependency.dir",
				layout.buildDirectory.dir("robolectric").get().asFile.path)
			// CI runs the tests on two machines: the screens of the app on
			// one, all else on the other. Without it, all of them run.
			val screens = "de/markusfisch/android/shadereditor/activity/**"
			when (val shard = providers.gradleProperty("testShard").orNull) {
				null -> {}
				"screens" -> it.include(screens)
				"rest" -> it.exclude(screens)
				else -> error("testShard is screens or rest, not $shard")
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
	implementation(libs.androidx.swiperefreshlayout)
	implementation(libs.androidx.preference)

	implementation(libs.androidx.camera.core)
	implementation(libs.androidx.camera.camera2)
	implementation(libs.androidx.camera.lifecycle)
	implementation(libs.androidx.core)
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

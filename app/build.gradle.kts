plugins {
	alias(libs.plugins.android.application)
}

// Languages of the app's own translations (the values-* folders in
// src/main/res, English being values). Libraries ship strings for about 85
// languages; only these are packaged. Add a new translation here too;
// LocaleFiltersTest fails when one is missing.
val appLocales = listOf("en", "ru", "uk", "zh", "zh-rTW")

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

// The files of an asset folder, listed once by the build: the app cannot list
// its assets cheaply, see AssetProjectFiles.
abstract class AssetIndex : DefaultTask() {
	@get:InputDirectory
	@get:PathSensitive(PathSensitivity.RELATIVE)
	abstract val folder: DirectoryProperty

	@get:OutputDirectory
	abstract val assets: DirectoryProperty

	@TaskAction
	fun write() {
		val root = folder.get().asFile
		assets.file("${root.name}.index").get().asFile.writeText(
			root.walk().filter { it.isFile && !it.name.startsWith(".") }
				.map { it.toRelativeString(root) }.sorted().joinToString("\n"))
	}
}

// Debug builds alone have the examples.
androidComponents {
	onVariants(selector().withBuildType("debug")) { variant ->
		val index = tasks.register<AssetIndex>("examplesIndex") {
			folder = layout.projectDirectory.dir("src/debug/assets/examples")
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
			it.systemProperty("app.locales", appLocales.joinToString(","))
			it.dependsOn(robolectricJars)
			it.systemProperty("robolectric.offline", "true")
			it.systemProperty("robolectric.dependency.dir",
				layout.buildDirectory.dir("robolectric").get().asFile.path)
		}
	}

	sourceSets {
		// licenses/fonts/<font>.txt ship as assets/fonts/<font>.txt
		getByName("main").assets.directories.add("../licenses")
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

	testImplementation(libs.junit)
	testImplementation(libs.robolectric)
	// The jar of Android 6 lacks the classes of javax.microedition.
	testImplementation(libs.opengl.api)
	androidTestImplementation(libs.androidx.test.runner)
}

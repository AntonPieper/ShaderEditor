package de.markusfisch.android.shadereditor.navigation;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The common words of tags in the app's languages, so that "#water" and
 * "#wasser" are one word, shown to each reader in theirs. They are here,
 * not in the resources, as a tag may be written in any of them whatever
 * the app speaks. A word that is not here stays as it is written.
 */
public final class TagWords {
	// English, the word that is kept, German, Russian, Ukrainian, Chinese,
	// Chinese of Taiwan.
	private static final String[] TABLE = {
			"start|Einstieg|начало|початок|入门|入門",
			"water|Wasser|вода|вода|水|水",
			"night|Nacht|ночь|ніч|夜晚|夜晚",
			"sky|Himmel|небо|небо|天空|天空",
			"space|Weltraum|космос|космос|太空|太空",
			"landscape|Landschaft|пейзаж|пейзаж|风景|風景",
			"hills|Hügel|холмы|пагорби|山丘|山丘",
			"city|Stadt|город|місто|城市|城市",
			"sea|Meer|море|море|海|海",
			"lake|See|озеро|озеро|湖|湖",
			"forest|Wald|лес|ліс|森林|森林",
			"winter|Winter|зима|зима|冬天|冬天",
			"fire|Feuer|огонь|вогонь|火|火",
			"clouds|Wolken|облака|хмари|云|雲",
			"light|Licht|свет|світло|光|光",
			"glow|Leuchten|свечение|світіння|发光|發光",
			"glass|Glas|стекло|скло|玻璃|玻璃",
			"sand|Sand|песок|пісок|沙|沙",
			"fish|Fische|рыбы|риби|鱼|魚",
			"calm|Ruhig|спокойное|спокійне|宁静|寧靜",
			"game|Spiel|игра|гра|游戏|遊戲",
			"music|Musik|музыка|музика|音乐|音樂",
			"tool|Werkzeug|инструмент|інструмент|工具|工具",
			"drawing|Zeichnen|рисование|малювання|绘画|繪畫",
			"image|Bild|изображение|зображення|图像|圖像",
			"video|Video|видео|відео|视频|影片",
			"text|Schrift|текст|текст|文字|文字",
			"map|Landkarte|карта|карта|地图|地圖",
			"math|Mathematik|математика|математика|数学|數學",
			"graph|Kurve|график|графік|曲线|曲線",
			"fractal|Fraktal|фрактал|фрактал|分形|碎形",
			"tiles|Kacheln|плитки|плитки|瓷砖|磁磚",
			"distortion|Verzerrung|искажение|спотворення|扭曲|扭曲",
			"symmetry|Symmetrie|симметрия|симетрія|对称|對稱",
			"particles|Partikel|частицы|частинки|粒子|粒子",
			"physics|Physik|физика|фізика|物理|物理",
			"fluid|Flüssigkeit|жидкость|рідина|流体|流體",
			"growth|Wachstum|рост|ріст|生长|生長",
			"blur|Unschärfe|размытие|розмиття|模糊|模糊",
			"edges|Kanten|края|краї|边缘|邊緣",
			"cellular-automaton|Zellautomat|клеточный автомат|клітинний автомат|元胞自动机|細胞自動機",
			"raymarching|Raymarching|рэймарчинг|реймарчинг|光线步进|光線步進",
			"raytracing|Raytracing|трассировка лучей|трасування променів|光线追踪|光線追蹤",
			"pixel-art|Pixel-Art|пиксель-арт|піксель-арт|像素画|像素藝術",
			"noise|Rauschen|шум|шум|噪声|雜訊",
			"color|Farbe|цвет|колір|颜色|顏色",
			"touch|Tippen|касание|дотик|触摸|觸控",
			"tilt|Neigen|наклон|нахил|倾斜|傾斜",
			"sound|Ton|звук|звук|声音|聲音",
			"microphone|Mikrofon|микрофон|мікрофон|麦克风|麥克風",
			"camera|Kamera|камера|камера|相机|相機",
			"clock|Uhr|часы|годинник|时钟|時鐘",
			"feedback|Feedback|обратная связь|зворотний зв'язок|反馈|回授",
			"vertices|Vertices|вершины|вершини|顶点|頂點",
			"3D|3D|3D|3D|3D|3D",
			"cloth|Stoff|ткань|тканина|布料|布料",
			"ball|Ball|мяч|м'яч|球|球",
			"animation|Animation|анимация|анімація|动画|動畫",
			"circle|Kreis|круг|коло|圆|圓",
	};

	// Both by the plain form of each name, and by the word that is kept.
	private static final Map<String, String> KEPT = new HashMap<>();
	private static final Map<String, String[]> NAMES = new HashMap<>();

	static {
		for (String line : TABLE) {
			String[] names = line.split("\\|");
			NAMES.put(names[0], names);
			for (String name : names) {
				KEPT.put(Tags.plain(name), names[0]);
			}
		}
		// The word of what has controls stays "controls", as the code says
		// it, and is shown as the button that opens them.
		String[] adjust = {"Adjust", "Anpassen", "Настроить", "Налаштувати",
				"调整", "調整"};
		NAMES.put("controls", adjust);
		KEPT.put("controls", "controls");
		for (String name : adjust) {
			KEPT.put(Tags.plain(name), "controls");
		}
	}

	private TagWords() {
	}

	/** The word to keep for written, which is it itself if not known. */
	static String of(String written) {
		String kept = KEPT.get(Tags.plain(written));
		return kept != null ? kept : written;
	}

	/**
	 * The word that is kept as a reader of language sees it, if typed, in
	 * its plain form, begins it or a name of it, else null.
	 */
	static String match(String kept, String typed, int language) {
		String[] names = NAMES.get(kept);
		if (names == null) {
			return Tags.plain(kept).startsWith(typed) ? kept : null;
		}
		// Also where none of its names is the word that is kept.
		if (Tags.plain(kept).startsWith(typed)) {
			return names[language];
		}
		for (String name : names) {
			if (Tags.plain(name).startsWith(typed)) {
				return names[language];
			}
		}
		return null;
	}

	/** The word that is kept as a reader of language sees it. */
	public static String name(String kept, int language) {
		String[] names = NAMES.get(kept);
		return names != null ? names[language] : kept;
	}

	/** Which of the names is a reader's of locale. */
	public static int language(Locale locale) {
		switch (locale.getLanguage()) {
			case "de":
				return 1;
			case "ru":
				return 2;
			case "uk":
				return 3;
			case "zh":
				String country = locale.getCountry();
				return locale.getScript().equals("Hant") ||
						locale.getScript().isEmpty() && (country.equals("TW") ||
								country.equals("HK") || country.equals("MO"))
						? 5 : 4;
			default:
				return 0;
		}
	}
}

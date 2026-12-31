package de.markusfisch.android.shadereditor.weather;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Answers as Open-Meteo gives them. */
final class Answers {
	private final Map<String, String> fields = new LinkedHashMap<>();
	private final int steps;

	Answers(int steps) {
		this.steps = steps;
		for (String field : Forecast.FIELDS.split(",")) {
			all(field, "0");
		}
	}

	/** The same in every step. */
	Answers all(String field, String value) {
		return with(field, String.join(",",
				Collections.nCopies(steps, value)));
	}

	Answers with(String field, String values) {
		fields.put(field, "[" + values + "]");
		return this;
	}

	Answers without(String field) {
		fields.remove(field);
		return this;
	}

	@Override
	public String toString() {
		var text = new StringBuilder("{\"latitude\":35.7,\"minutely_15\":{" +
				"\"time\":[1798752600]");
		fields.forEach((field, values) -> text.append(",\"").append(field)
				.append("\":").append(values));
		return text.append("}}").toString();
	}
}

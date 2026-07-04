package com.dataearth.cidashboard.event;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;

public enum Provider {
	GITHUB, GITLAB;

	@JsonValue
	public String json() {
		return name().toLowerCase(Locale.ROOT);
	}
}

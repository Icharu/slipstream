package com.dataearth.cidashboard.webhook;

import com.fasterxml.jackson.databind.JsonNode;

final class Json {

	private Json() {
	}

	static String text(JsonNode node, String... path) {
		JsonNode current = node;
		for (String field : path) {
			if (current == null) {
				return null;
			}
			current = current.get(field);
		}
		return current == null || current.isNull() ? null : current.asText();
	}

	static String firstText(JsonNode node, String[]... paths) {
		for (String[] path : paths) {
			String value = text(node, path);
			if (value != null && !value.isBlank()) {
				return value;
			}
		}
		return null;
	}

	static String stripRefsHeads(String ref) {
		if (ref == null) {
			return null;
		}
		return ref.startsWith("refs/heads/") ? ref.substring("refs/heads/".length()) : ref;
	}
}

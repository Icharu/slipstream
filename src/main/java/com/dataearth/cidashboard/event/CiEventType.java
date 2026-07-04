package com.dataearth.cidashboard.event;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;

public enum CiEventType {
	PUSH, PIPELINE_STARTED, JOB_FAILED, DEPLOY_SUCCEEDED, DEPLOY_FAILED;

	@JsonValue
	public String json() {
		return name().toLowerCase(Locale.ROOT);
	}
}

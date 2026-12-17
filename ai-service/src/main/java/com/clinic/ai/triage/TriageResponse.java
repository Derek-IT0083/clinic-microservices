package com.clinic.ai.triage; //對外的完整格式

public record TriageResponse(String suggestedDepartment, Urgency urgency, String reason, String disclaimer) {}
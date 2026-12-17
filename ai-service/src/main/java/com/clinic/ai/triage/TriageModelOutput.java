package com.clinic.ai.triage; //模型負責填的部分

public record TriageModelOutput(String suggestedDepartment, Urgency urgency, String reason) {}

package edu.university.erp.workflow;

/** Published when a request is finally approved or rejected, so the owning module can update its record. */
public record ApprovalCompletedEvent(Long requestId, String entityType, String entityId, ApprovalRequest.Status outcome) {
}

package edu.university.erp.exam;

/** Published by M08 when approved awards are released. M09 consumes it after the release commits. */
public record AwardsReleasedEvent(Long releaseId, Long examId, int releaseNo) {}

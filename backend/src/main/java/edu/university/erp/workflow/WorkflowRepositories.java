package edu.university.erp.workflow;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, Long> {
    Optional<WorkflowDefinition> findByCode(String code);
}

interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, Long> {
    List<ApprovalRequest> findByRequestedByOrderByCreatedAtDesc(String requestedBy);

    @Query("""
           select r from ApprovalRequest r join r.definition d join d.steps s
           where r.status = edu.university.erp.workflow.ApprovalRequest.Status.PENDING
             and s.stepOrder = r.currentStep and s.approverRole in :roles
           order by r.createdAt
           """)
    List<ApprovalRequest> inbox(@Param("roles") Collection<String> roles);

    boolean existsByEntityTypeAndEntityIdAndStatus(String entityType, String entityId, ApprovalRequest.Status status);
}

interface ApprovalActionRepository extends JpaRepository<ApprovalAction, Long> {
    List<ApprovalAction> findByRequestIdOrderByActedAtAscIdAsc(Long requestId);
}

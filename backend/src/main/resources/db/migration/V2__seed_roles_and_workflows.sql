INSERT INTO app_role (code, name, description) VALUES
 ('ADMIN',     'System Administrator', 'Full access to platform configuration'),
 ('REGISTRAR', 'Registrar',            'Owns master data and academic records'),
 ('DEAN',      'Dean',                 'School-level approvals'),
 ('HOD',       'Head of Department',   'Department-level approvals'),
 ('FACULTY',   'Faculty',              'Teaching staff'),
 ('STUDENT',   'Student',              'Enrolled student'),
 ('EVALUATOR', 'Evaluator',            'Answer-script evaluator'),
 ('FINANCE',   'Finance Officer',      'Fees and accounts'),
 ('AUDITOR',   'Auditor',              'Read-only access to audit trail'),
 ('IQAC',      'IQAC Coordinator',     'Quality assurance and accreditation');

-- The default admin user is created at startup by AdminBootstrap (password from ERP_ADMIN_PASSWORD).

-- Example workflow: new course approval HOD -> Dean -> Registrar
INSERT INTO workflow_definition (code, name, entity_type) VALUES ('COURSE_APPROVAL', 'New course approval', 'COURSE');
INSERT INTO workflow_step (definition_id, step_order, name, approver_role, sla_hours)
SELECT id, 1, 'HOD review',       'HOD',       48 FROM workflow_definition WHERE code='COURSE_APPROVAL' UNION ALL
SELECT id, 2, 'Dean review',      'DEAN',      48 FROM workflow_definition WHERE code='COURSE_APPROVAL' UNION ALL
SELECT id, 3, 'Registrar sign-off','REGISTRAR', 72 FROM workflow_definition WHERE code='COURSE_APPROVAL';

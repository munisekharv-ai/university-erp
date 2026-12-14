// Field definitions for each master-data entity. `ref` fields render as a dropdown of the parent entity.
export const ENTITIES = {
  campuses: {
    label: 'Campuses',
    fields: [
      { name: 'code', label: 'Code', required: true },
      { name: 'name', label: 'Name', required: true },
      { name: 'address', label: 'Address' },
    ],
  },
  schools: {
    label: 'Schools',
    fields: [
      { name: 'code', label: 'Code', required: true },
      { name: 'name', label: 'Name', required: true },
      { name: 'campus', label: 'Campus', ref: 'campuses', required: true },
    ],
  },
  departments: {
    label: 'Departments',
    fields: [
      { name: 'code', label: 'Code', required: true },
      { name: 'name', label: 'Name', required: true },
      { name: 'school', label: 'School', ref: 'schools', required: true },
    ],
  },
  programs: {
    label: 'Programs',
    fields: [
      { name: 'code', label: 'Code', required: true },
      { name: 'name', label: 'Name', required: true },
      { name: 'level', label: 'Level', options: ['DIPLOMA', 'UG', 'PG', 'PHD', 'CERTIFICATE'], required: true },
      { name: 'durationYears', label: 'Duration (years)', type: 'number', required: true },
      { name: 'totalCredits', label: 'Total credits', type: 'number' },
      { name: 'department', label: 'Department', ref: 'departments', required: true },
    ],
  },
  regulations: {
    label: 'Regulations',
    fields: [
      { name: 'code', label: 'Code', required: true },
      { name: 'name', label: 'Name', required: true },
      { name: 'program', label: 'Program', ref: 'programs', required: true },
      { name: 'effectiveFrom', label: 'Effective from', type: 'date', required: true },
    ],
  },
  courses: {
    label: 'Courses',
    fields: [
      { name: 'code', label: 'Code', required: true },
      { name: 'title', label: 'Title', required: true },
      { name: 'credits', label: 'Credits', type: 'number', step: '0.5', required: true },
      { name: 'courseType', label: 'Type', options: ['THEORY', 'LAB', 'PROJECT', 'ELECTIVE', 'AUDIT'], required: true },
      { name: 'department', label: 'Department', ref: 'departments', required: true },
    ],
  },
  'academic-years': {
    label: 'Academic years',
    fields: [
      { name: 'code', label: 'Code (e.g. 2026-27)', required: true },
      { name: 'startDate', label: 'Start date', type: 'date', required: true },
      { name: 'endDate', label: 'End date', type: 'date', required: true },
      { name: 'current', label: 'Current year', type: 'checkbox' },
    ],
  },
}

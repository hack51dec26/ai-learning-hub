import { sessions } from './demo-sessions.ts'
import type { Course, Learning, Person, Request, Settings, Snapshot } from './model.ts'

export const defaults: Settings = {
  referenceDate: '2026-12-10', reportingStart: '2026-01-01', movementDate: '2026-12-02',
  shortHours: 20, shortWarning: 15, longWarning: 30, certificationWarning: 60,
  trainingApprover: sessions.Training.email, financeApprover: sessions.Finance.email,
}
export const reports = ['adriana', 'eva', 'tiago']
const people: Person[] = [
  { id: 'adriana', name: 'Adriana Esteves', company: 'KLX', bu: 'LCL', department: 'FBI - BUS', job: 'Consultora', kind: 'Internal', compliance: 'Non-Compliant', nextDeadline: '2026-12-15' },
  { id: 'eva', name: 'Eva Oliveira', company: 'KLX', bu: 'LCL', department: 'FBI - BUS', job: 'Consultora', kind: 'Internal', compliance: 'At Risk', nextDeadline: '2026-12-20' },
  { id: 'tiago', name: 'Tiago Almeida', company: 'KLX', bu: 'LCL', department: 'CRE - PGC', job: 'Analista', kind: 'Internal', compliance: 'Compliant', nextDeadline: null },
  { id: 'leonor', name: 'Leonor Barros', company: 'KLX', bu: 'CACIB', department: 'Dados', job: 'Analista', kind: 'External', compliance: 'Not Applicable', nextDeadline: null },
  { id: 'rui', name: 'Rui Dias', company: 'KLX', bu: null, department: 'Operações', job: 'Consultor', kind: 'External', compliance: 'Unresolved', nextDeadline: null },
]
const catalog: [string, string, Course['provider'], string, number, number][] = [
  ['media', 'Media update: From text-to-image to 3D and beyond', 'LinkedIn', 'Tecnologia', 1, 0],
  ['budgets', 'Project Management Foundations: Budgets', 'LinkedIn', 'Gestão', 1.5, 0],
  ['sql', 'SQL Essential Training', 'LinkedIn', 'Tecnologia', 3, 0],
  ['data', 'Data classification Microsoft 365', 'IFCAM', 'Compliance', 0.4, 0],
  ['rgpd', 'Règlement général de protection des données (RGPD)', 'IFCAM', 'Compliance', 0.6, 0],
  ['copilot', 'Microsoft Copilot Essentials by Microsoft Press', 'LinkedIn', 'Tecnologia', 1.2, 0],
  ['gen-ai', 'Generative AI Foundations - Getting Started', 'Pluralsight', 'Tecnologia', 0.4, 0],
  ['cyber', 'Fondamentaux de la Cybersécurité', 'IFCAM', 'Compliance', 1, 150],
  ['docker', 'Docker Deep Dive', 'Pluralsight', 'Tecnologia', 3.8, 0],
  ['azure', 'Microsoft Azure AI Cloud Developer Associate (AI-102)', 'LinkedIn', 'Tecnologia', 24, 150],
  ['python', 'Python for Data Science and Machine Learning Essentials', 'LinkedIn', 'Tecnologia', 4, 150],
  ['scrum', 'Scrum: The Basics', 'LinkedIn', 'Gestão', 1, 0],
]
const courses: Course[] = catalog.map(([id, title, provider, category, hours, cost]) => ({
  id, title, provider, category, hours, cost, active: true,
  description: `Formação de ${category} disponibilizada por ${provider}.`, url: `https://training.example.invalid/courses/${id}`,
}))
export function learningFrom(course: Course, input: Omit<Learning, 'courseId' | 'title' | 'provider' | 'url'>): Learning {
  return { ...input, courseId: course.id, title: course.title, provider: course.provider, url: course.url }
}
const learningRows: [string, string, string, Learning['target'], number, Learning['status'], Learning['compliance']][] = [
  ['a1', 'adriana', 'media', '2026-12-01', 40, 'Not Completed', 'Non-Compliant'],
  ['a2', 'adriana', 'budgets', '2026-12-15', 20, 'In Progress', 'At Risk'],
  ['a3', 'adriana', 'sql', '2027-02-01', 0, 'Not Started', 'Compliant'],
  ['a4', 'adriana', 'data', '2026-11-20', 100, 'Completed', 'Compliant'],
  ['a5', 'adriana', 'rgpd', '2026-11-28', 100, 'Completed', 'Compliant'],
  ['a6', 'eva', 'rgpd', '2026-12-20', 60, 'In Progress', 'At Risk'],
  ['a7', 'tiago', 'rgpd', '2026-12-18', 100, 'Completed', 'Compliant'],
]
const learning = learningRows.map(([id, personId, courseId, target, progress, status, compliance]) =>
  learningFrom(courses.find(course => course.id === courseId)!, { id, personId, target, progress, status, compliance, type: 'Mandatory' }))
for (const [index, courseId] of ['copilot', 'gen-ai'].entries()) {
  learning.push(learningFrom(courses.find(course => course.id === courseId)!, {
    id: `rec-${index}`, personId: 'adriana', target: null, progress: 0, status: 'Not Started',
    compliance: null, type: 'Recommendation', recommendedBy: index === 0 ? 'Adriana Ramos' : 'Equipa de Formação',
  }))
}
const requests: Request[] = [
  { id: 'R055', personId: 'adriana', personName: 'Adriana Esteves', title: courses[9].title, kind: 'Course', courseId: 'azure', cost: 150, hours: 24, justification: 'Preparação para a certificação Azure AI.', costCentre: 'LCL-024', submitted: '2026-11-20', status: 'Pending', stage: 'Manager', decisions: [] },
  { id: 'R058', personId: 'eva', personName: 'Eva Oliveira', title: courses[10].title, kind: 'Course', courseId: 'python', cost: 150, hours: 4, justification: 'Desenvolvimento de competências de dados.', costCentre: 'LCL-024', submitted: '2026-11-21', status: 'Pending', stage: 'Training', decisions: [{ stage: 'Manager', decision: 'Approved', comment: 'Aprovado para o projeto.', at: '2026-11-23' }] },
  { id: 'R008', personId: 'leonor', personName: 'Leonor Barros', title: courses[7].title, kind: 'Course', courseId: 'cyber', cost: 150, hours: 1, justification: 'Formação requerida pelo cliente.', costCentre: 'CACIB-013', submitted: '2026-11-18', status: 'Pending', stage: 'Finance', decisions: [{ stage: 'Manager', decision: 'Approved', comment: '', at: '2026-11-20' }, { stage: 'Training', decision: 'Approved', comment: '', at: '2026-11-22' }] },
]
export const baseline: Snapshot = {
  referenceDate: defaults.referenceDate, settings: defaults, people, courses, learning, requests,
  certifications: [
    { id: 'cert-1', personId: 'adriana', personName: 'Adriana Esteves', name: 'Synthetic Professional Certificate', issuer: 'Example Institute', obtained: '2025-12-31', expiry: '2027-12-31', relevant: true, evidence: 'evidence://CERT001', state: 'Validated', compliance: 'Compliant', renews: null },
    { id: 'cert-2', personId: 'eva', personName: 'Eva Oliveira', name: 'Data Literacy Essentials', issuer: 'Example Institute', obtained: '2026-07-12', expiry: '2027-01-15', relevant: true, evidence: 'evidence://CERT002', state: 'Pending', compliance: null, renews: null },
  ],
  paths: [{ id: 'path-1', personId: 'adriana', title: 'Fundamentos de dados e segurança', progress: 60, modules: [
    { id: 'p1', title: 'Classificação de dados', mandatory: true, status: 'Completed', evidence: 'Atividade IFCAM · demo' },
    { id: 'p2', title: 'Proteção de dados (RGPD)', mandatory: true, status: 'Completed', evidence: 'Atividade IFCAM · demo' },
    { id: 'p3', title: 'Fundamentos de segurança', mandatory: true, status: 'Completed', evidence: 'Atividade suplementar · demo' },
    { id: 'p4', title: 'Introdução a SQL', mandatory: true, status: 'In Progress' },
    { id: 'p5', title: 'Governação de dados', mandatory: true, status: 'Not Started' },
    { id: 'p6', title: 'Visualização de dados', mandatory: false, status: 'Not Started' },
  ] }],
  platforms: [
    { personId: 'adriana', provider: 'IFCAM', associated: true, entitlement: 'Active' },
    { personId: 'adriana', provider: 'LinkedIn', associated: true, entitlement: 'Unknown' },
    { personId: 'adriana', provider: 'Pluralsight', associated: false, entitlement: 'Inactive' },
  ],
  notifications: [], audit: [], imports: [], sync: null,
}

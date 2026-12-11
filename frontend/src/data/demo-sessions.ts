import type { Role, Session } from './model.ts'

export const sessions: Record<Session['role'], Session> = {
  Employee: { role: 'Employee', personId: 'adriana', name: 'Adriana Esteves', email: 'adriana.esteves.00279@example.invalid' },
  Manager: { role: 'Manager', personId: 'manager', name: 'Adriana Ramos', email: 'adriana.ramos.01875@example.invalid' },
  Training: { role: 'Training', personId: 'pedro', name: 'Pedro Almeida Luar', email: 'pedro.almeida.luar.00030@example.invalid' },
  Finance: { role: 'Finance', personId: 'pedro', name: 'Pedro Almeida Luar', email: 'pedro.almeida.luar.00030@example.invalid' },
}
const roleKey = 'klx-demo-role'
export function currentDemoSession() {
  try {
    const role = sessionStorage.getItem(roleKey)
    if (role && Object.hasOwn(sessions, role)) return sessions[role as Role]
  } catch { /* The initial role is available without storage. */ }
  return sessions.Employee
}

export function selectDemoSession(role: Role) {
  try { sessionStorage.setItem(roleKey, role) } catch { /* Role switching also works in memory. */ }
  return sessions[role]
}

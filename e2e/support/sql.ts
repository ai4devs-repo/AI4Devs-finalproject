import { execFileSync } from 'node:child_process';

/**
 * Datos que la API aún no puede crear (préstamos APROBADO/ENTREGADO antes de PLAB-60, equipos dados de baja antes
 * de HU-02b). Se insertan por SQL directo en el contenedor MySQL del stack de prueba DESECHABLE; nunca se borra
 * nada (borrado lógico, A-7). Solo se activa si se definen las dos variables; sin ellas las pruebas que lo necesitan
 * se omiten con un motivo explícito (no se inventan datos ni se toca ninguna base real).
 *
 *   E2E_MYSQL_CONTAINER      nombre del contenedor MySQL (p. ej. prestalab-qa-mysql-1)
 *   E2E_MYSQL_ROOT_PASSWORD  contraseña root desechable del stack (DB_ROOT_PASSWORD)
 *
 * La contraseña viaja por la variable MYSQL_PWD del proceso (no aparece en la línea de comandos) y el SQL por stdin.
 */
export function sqlAvailable(): boolean {
  return Boolean(process.env.E2E_MYSQL_CONTAINER && process.env.E2E_MYSQL_ROOT_PASSWORD);
}

export const SQL_SKIP_REASON =
  'Requiere SQL directo: defina E2E_MYSQL_CONTAINER y E2E_MYSQL_ROOT_PASSWORD (stack de prueba desechable). ' +
  'Los estados APROBADO/ENTREGADO/VENCIDO/DEVUELTO no se alcanzan por la API (HU-05) y la baja de equipos es HU-02b.';

/** Ejecuta SQL en la base `prestalab` del stack de prueba y devuelve la salida (sin cabeceras, separada por tabuladores). */
export function runSql(sql: string): string {
  const container = process.env.E2E_MYSQL_CONTAINER;
  const password = process.env.E2E_MYSQL_ROOT_PASSWORD;
  if (!container || !password) {
    throw new Error(SQL_SKIP_REASON);
  }
  return execFileSync(
    'docker',
    ['exec', '-i', '-e', 'MYSQL_PWD', container, 'mysql', '-uroot', '--batch', '--skip-column-names', 'prestalab'],
    { input: sql, env: { ...process.env, MYSQL_PWD: password }, encoding: 'utf8' },
  ).trim();
}

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
const ISO_DATETIME = /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/;

function integer(value: number, name: string): number {
  if (!Number.isInteger(value) || value < 0) {
    throw new Error(`${name} debe ser un entero no negativo`);
  }
  return value;
}

function date(value: string): string {
  if (!ISO_DATE.test(value)) {
    throw new Error(`Fecha inválida: ${value}`);
  }
  return `'${value}'`;
}

function email(value: string): string {
  if (!/^[a-z0-9._-]+@[a-z0-9.-]+$/i.test(value)) {
    throw new Error(`Correo inválido: ${value}`);
  }
  return value;
}

function datetime(value: string): string {
  if (!ISO_DATETIME.test(value)) {
    throw new Error(`Fecha y hora inválidas: ${value}`);
  }
  return `'${value}'`;
}

/** Suma días a una fecha ISO (yyyy-MM-dd) sin depender de la zona del proceso. */
export function plusDays(isoDate: string, days: number): string {
  const [y, m, d] = isoDate.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
}

export type SeedStatus = 'SOLICITADO' | 'APROBADO' | 'ENTREGADO' | 'VENCIDO' | 'DEVUELTO' | 'NO_RECOGIDO' | 'CANCELADO';

export interface SeedLoan {
  equipmentId: number;
  quantity: number;
  status: SeedStatus;
  /** yyyy-MM-dd */
  start: string;
  /** yyyy-MM-dd */
  end: string;
  /** Hora de aprobación del APROBADO (yyyy-MM-dd HH:mm:ss). Por omisión, las 10:00 del día anterior al inicio. */
  approvedAt?: string;
  /** Fin del plazo de recogida (yyyy-MM-dd HH:mm:ss). Por omisión, las 10:00 del día de inicio. */
  pickupDeadline?: string;
  /** Correo del estudiante titular (cuenta existente). Por omisión, la cuenta demo estudiante1. */
  studentEmail?: string;
}

const STUDENT = 'estudiante1.demo@institucion.edu';
const STAFF = 'encargado1.demo@institucion.edu';

/**
 * Inserta un préstamo con un solo ítem en el estado indicado, con los campos que exigen los CHECK de V4 (los mismos
 * que usa LoansMigrationIT). Devuelve el id del préstamo. Solo valores validados (números y fechas ISO).
 */
export function insertLoan(loan: SeedLoan): number {
  const quantity = integer(loan.quantity, 'quantity');
  const equipmentId = integer(loan.equipmentId, 'equipmentId');
  const approvedAt = loan.approvedAt ?? `${plusDays(loan.start, -1)} 10:00:00`;
  const deadline = loan.pickupDeadline ?? `${loan.start} 10:00:00`;
  const student = `(SELECT id FROM users WHERE email = '${email(loan.studentEmail ?? STUDENT)}')`;
  const staff = `(SELECT id FROM users WHERE email = '${STAFF}')`;

  const columns = ['student_id', 'status', 'start_date', 'end_date'];
  const values = [student, "'SOLICITADO'", date(loan.start), date(loan.end)];
  const add = (column: string, value: string): void => {
    columns.push(column);
    values.push(value);
  };
  const approval = (): void => {
    add('approved_at', datetime(approvedAt));
    add('approved_by', staff);
    add('pickup_deadline', datetime(deadline));
  };

  switch (loan.status) {
    case 'SOLICITADO':
      break;
    case 'APROBADO':
      values[1] = "'APROBADO'";
      approval();
      break;
    case 'ENTREGADO':
    case 'VENCIDO':
    case 'DEVUELTO':
      values[1] = `'${loan.status}'`;
      approval();
      add('delivered_at', datetime(`${loan.start} 09:00:00`));
      add('delivered_by', staff);
      if (loan.status === 'DEVUELTO') {
        add('returned_at', datetime(`${loan.start} 11:00:00`));
        add('returned_by', staff);
      }
      break;
    case 'NO_RECOGIDO':
      values[1] = "'RECHAZADO'";
      approval();
      add('closed_at', datetime(deadline));
      add('closure_reason', "'NO_RECOGIDO'");
      break;
    case 'CANCELADO':
      values[1] = "'CANCELADO'";
      add('closed_at', datetime(`${plusDays(loan.start, -1)} 18:00:00`));
      add('closed_by', student);
      add('closure_reason', "'CANCELACION_USUARIO'");
      break;
  }

  const sql = `
    INSERT INTO loans (${columns.join(', ')}) VALUES (${values.join(', ')});
    SET @loan_id = LAST_INSERT_ID();
    INSERT INTO loan_items (loan_id, equipment_id, quantity) VALUES (@loan_id, ${equipmentId}, ${quantity});
    SELECT @loan_id;`;
  return Number(runSql(sql).split('\n').pop());
}

/** Simula la reducción automática del total por una devolución con pérdidas (HU-05d): no pasa por la API de edición. */
export function setTotalUnits(equipmentId: number, totalUnits: number): void {
  runSql(`UPDATE equipment SET total_units = ${integer(totalUnits, 'totalUnits')} WHERE id = ${integer(equipmentId, 'equipmentId')};`);
}

/** Baja lógica de un equipo (deleted_at) mientras HU-02b no exponga el endpoint. */
export function retireEquipment(equipmentId: number): void {
  runSql(`UPDATE equipment SET deleted_at = CURRENT_TIMESTAMP WHERE id = ${integer(equipmentId, 'equipmentId')};`);
}

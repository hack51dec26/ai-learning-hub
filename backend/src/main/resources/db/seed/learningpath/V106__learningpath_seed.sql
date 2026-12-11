-- Módulo learningpath: carga inicial (Learning_Paths.csv e Learning_Path_Assignments.csv).

INSERT INTO learning_path (path_id, path_name) VALUES
  ('LP001', 'Integrated Professional Development');

INSERT INTO learning_path_module (module_id, path_id, course_id, mandatory, sequence) VALUES
  ('LM01', 'LP001', 'C00043', true, '1'),
  ('LM02', 'LP001', 'C00044', true, '2'),
  ('LM03', 'LP001', 'C00045', true, '3'),
  ('LM04', 'LP001', 'C00046', true, '4'),
  ('LM05', 'LP001', 'C00047', true, '5');

INSERT INTO learning_path_assignment (path_assignment_id, employee_id, path_id, assigned_date, target_date, provenance)
SELECT v.path_assignment_id, e.employee_id, v.path_id, v.assigned_date::date, v.target_date::date, v.provenance
FROM (VALUES
  ('LA001', 'teresa.almeida.00029@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA002', 'pedro.almeida.luar.00030@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA003', 'marta.almeida.00033@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA004', 'goncalo.almeida.00036@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA005', 'antonio.almeida.00038@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA006', 'hugo.almeida.00046@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA007', 'sara.almeida.00047@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA008', 'leonor.barros.00064@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA009', 'carolina.barros.00068@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA010', 'joao.barros.00075@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA011', 'diana.barros.00078@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA012', 'salvador.barros.00079@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA013', 'eva.barros.00080@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA014', 'santiago.barros.00081@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA015', 'rafael.barros.00083@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA016', 'teresa.barros.00086@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA017', 'pedro.barros.00087@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA018', 'helena.barros.00094@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA019', 'isabel.barros.00096@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA020', 'luis.barros.00099@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA021', 'vasco.barros.00101@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA022', 'daniela.barros.00114@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA023', 'ines.cardoso.00115@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA024', 'mariana.cardoso.00129@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA025', 'guilherme.cardoso.00134@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA026', 'diana.cardoso.00135@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA027', 'marta.cardoso.luar.00147@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA028', 'goncalo.cardoso.00150@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA029', 'manuel.cardoso.00154@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic'),
  ('LA030', 'ricardo.cardoso.00170@example.invalid', 'LP001', '2026-11-20', '2026-12-20', 'Synthetic')
) AS v(path_assignment_id, email, path_id, assigned_date, target_date, provenance)
JOIN employee e ON e.primary_email = v.email;

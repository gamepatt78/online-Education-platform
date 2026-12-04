(() => {
  'use strict';

  const panel = document.getElementById('assessment-work');
  if (!panel) return;
  const mode = panel.dataset.mode;
  const teacher = mode.startsWith('teacher');
  const admin = mode.startsWith('admin');
  const token = admin ? localStorage.getItem('admin_token') : teacher
    ? localStorage.getItem('teacher_token') || sessionStorage.getItem('teacher_token')
    : localStorage.getItem('token');
  if (!token) return;
  const role = admin ? 'admin' : teacher ? 'teachers' : 'students';
  const root = '/api/' + role;
  const message = panel.querySelector('[role=status]');
  const content = panel.querySelector('[data-content]');

  function node(parent, tag, text) {
    const item = document.createElement(tag);
    if (text) item.textContent = text;
    parent.append(item);
    return item;
  }

  async function api(path, body, method = 'POST') {
    const options = { headers: { Authorization: 'Bearer ' + token } };
    if (body !== undefined) {
      options.method = method;
      if (body instanceof FormData) options.body = body;
      else {
        options.headers['Content-Type'] = 'application/json';
        options.body = JSON.stringify(body);
      }
    }
    const response = await fetch(root + path, options);
    if (!response.ok) {
      const error = await response.json().catch(() => null);
      throw new Error(error?.message || 'Request failed (' + response.status + ').');
    }
    if (response.status === 204 || !response.headers.get('content-type')) return null;
    return response.headers.get('content-type').includes('application/json') ? response.json() : response.blob();
  }

  function action(callback) {
    return async event => {
      event?.preventDefault();
      const button = event?.submitter || (event?.currentTarget instanceof HTMLButtonElement ? event.currentTarget : null);
      if (button) button.disabled = true;
      message.textContent = '';
      try {
        await callback();
      } catch (error) {
        message.textContent = error.message;
      } finally {
        if (button) button.disabled = false;
      }
    };
  }

  function button(parent, label, callback) {
    const control = node(parent, 'button', label);
    control.type = 'button';
    control.addEventListener('click', action(callback));
    return control;
  }

  function field(parent, label, type, required = true) {
    const wrapper = node(parent, 'label', label);
    const input = node(wrapper, type === 'textarea' ? 'textarea' : 'input');
    if (type !== 'textarea') input.type = type;
    input.required = required;
    return input;
  }

  function submitButton(form, label, callback) {
    node(form, 'button', label).type = 'submit';
    form.addEventListener('submit', action(callback));
  }

  async function download(path) {
    const blob = await api(path);
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    const extension = { 'image/png': 'png', 'image/jpeg': 'jpg', 'application/pdf': 'pdf' }[blob.type];
    link.download = 'submission.' + (extension || 'bin');
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function studentAssignments() {
    const [assignments, submissions] = await Promise.all([api('/assignments'), api('/assignment-work')]);
    content.replaceChildren();
    if (!assignments.length) node(content, 'p', 'No published assignments for your courses.');
    for (const assignment of assignments) {
      const section = node(content, 'section');
      node(section, 'h3', assignment.title);
      node(section, 'p', assignment.description);
      if (assignment.deadline) node(section, 'p', 'Due ' + assignment.deadline + ' (UTC)');
      const submitted = submissions.find(row => Number(row.assignment_id) === Number(assignment.id));
      if (submitted) {
        node(section, 'p', submitted.grade == null ? 'Submitted' : 'Grade ' + submitted.grade + ' / ' + assignment.total_marks);
        if (submitted.feedback) node(section, 'p', submitted.feedback);
        if (submitted.has_attachment) button(section, 'Download attachment', () => download('/assignments/' + assignment.id + '/attachment'));
        continue;
      }
      const form = node(section, 'form');
      const text = field(form, 'Your submission', 'textarea');
      text.maxLength = 20000;
      const file = field(form, 'Attachment (optional)', 'file', false);
      file.accept = 'application/pdf,image/png,image/jpeg';
      submitButton(form, 'Submit assignment', async () => {
        let body = { text: text.value };
        if (file.files.length) {
          body = new FormData();
          body.set('text', text.value);
          body.set('file', file.files[0]);
        }
        await api('/assignments/' + assignment.id + '/submissions', body);
        await studentAssignments();
        message.textContent = 'Assignment submitted.';
      });
    }
  }

  async function teacherAssignments() {
    const result = await api('/assignments');
    content.replaceChildren();
    for (const assignment of result.data || []) {
      const section = node(content, 'section');
      node(section, 'h3', assignment.title);
      const reviews = node(section, 'div');
      button(section, 'Load submissions', async () => {
        const base = '/assignments/' + assignment.id + '/submissions';
        const rows = await api(base);
        reviews.replaceChildren();
        if (!rows.length) node(reviews, 'p', 'No submissions yet.');
        for (const row of rows) {
          const form = node(reviews, 'form');
          node(form, 'h4', row.student_name);
          node(form, 'p', row.submission_text);
          if (row.has_attachment) button(form, 'Download attachment', () => download(base + '/' + row.student_id + '/attachment'));
          const grade = field(form, 'Grade', 'number');
          grade.min = 0;
          grade.max = assignment.total_marks;
          grade.value = row.grade ?? '';
          const feedback = field(form, 'Feedback', 'textarea', false);
          feedback.value = row.feedback ?? '';
          feedback.maxLength = 4000;
          submitButton(form, 'Save grade', async () => {
            await api(base + '/' + row.student_id, { grade: Number(grade.value), feedback: feedback.value }, 'PUT');
            message.textContent = 'Grade saved.';
          });
        }
      });
    }
  }

  async function studentExams() {
    const exams = await api('/official-exams');
    content.replaceChildren();
    if (!exams.length) node(content, 'p', 'No official examinations for your courses.');
    for (const exam of exams) {
      const section = node(content, 'section');
      const path = '/official-exams/' + exam.id;
      node(section, 'h3', exam.title);
      node(section, 'p', new Date(exam.opens_at).toLocaleString() + ' – ' + new Date(exam.closes_at).toLocaleString());
      if (exam.published) {
        button(section, 'View result', async () => {
          const result = await api(path + '/result');
          message.textContent = 'Score ' + result.score + ' / ' + result.total;
        });
      } else {
        const form = node(section, 'div');
        button(section, 'Start or resume', async () => {
          const attempt = await api(path + '/start', {});
          form.replaceChildren();
          node(form, 'p', 'Answers save individually. Exam closes at ' + new Date(attempt.expiresAt).toLocaleTimeString());
          attempt.questions.forEach((question, index) => {
            const group = node(form, 'fieldset');
            node(group, 'legend', question.text);
            question.options.forEach((option, optionIndex) => {
              const label = node(group, 'label', option);
              const radio = node(label, 'input');
              radio.type = 'radio';
              radio.name = 'exam-' + exam.id + '-question-' + index;
              radio.checked = attempt.answers[index] === optionIndex;
              radio.addEventListener('change', action(async () => {
                await api(path + '/answer', { question: index, option: optionIndex }, 'PUT');
                message.textContent = 'Answer saved.';
              }));
            });
          });
          button(form, 'Submit exam', async () => {
            await api(path + '/submit', {});
            form.replaceChildren();
            message.textContent = 'Exam submitted.';
          });
        });
      }
    }
  }

  async function teacherExams() {
    const [courses, exams] = await Promise.all([api('/courses'), api('/official-exams')]);
    content.replaceChildren();
    const form = node(content, 'form');
    const selector = node(node(form, 'label', 'Course'), 'select');
    selector.required = true;
    for (const course of courses.data || []) {
      node(selector, 'option', course.title).value = course.id;
    }
    const title = field(form, 'Exam title', 'text');
    title.maxLength = 120;
    const opens = field(form, 'Opens (local time)', 'datetime-local');
    const closes = field(form, 'Closes (local time)', 'datetime-local');
    const duration = field(form, 'Duration in minutes', 'number');
    duration.min = 1;
    duration.max = 1440;
    const questions = node(form, 'div');
    const rows = [];
    const add = () => {
      const group = node(questions, 'fieldset');
      node(group, 'legend', 'Question ' + (rows.length + 1));
      const text = field(group, 'Question', 'text');
      const options = field(group, 'Options, one per line', 'textarea');
      const correct = field(group, 'Correct option number', 'number');
      correct.min = 1;
      rows.push({ text, options, correct });
    };
    add();
    button(form, 'Add question', add);
    submitButton(form, 'Schedule examination', async () => {
      await api('/official-exams', {
        courseId: Number(selector.value), title: title.value, opensAt: new Date(opens.value).toISOString(),
        closesAt: new Date(closes.value).toISOString(), durationSeconds: Number(duration.value) * 60,
        questions: rows.map(row => ({
          text: row.text.value, options: row.options.value.split('\n').map(line => line.trim()).filter(Boolean),
          correct: Number(row.correct.value) - 1
        }))
      });
      await teacherExams();
      message.textContent = 'Examination scheduled.';
    });
    for (const exam of exams) {
      const section = node(content, 'section');
      node(section, 'h3', exam.title);
      node(section, 'p', exam.published ? 'Results published' : 'Closes ' + new Date(exam.closes_at).toLocaleString());
      const editor = node(section, 'div');
      button(section, 'Edit questions', async () => {
        const details = await api('/official-exams/' + exam.id);
        editor.replaceChildren();
        if (!details.editable) {
          node(editor, 'p', 'Questions are locked.');
          return;
        }
        questionEditor(editor, details.questions, async rows => {
          await api('/official-exams/' + exam.id + '/questions', rows, 'PUT');
          editor.replaceChildren();
          message.textContent = 'Questions saved.';
        });
      });
      if (!exam.published && new Date(exam.closes_at) <= new Date()) button(section, 'Publish results', async () => {
        await api('/official-exams/' + exam.id + '/publish', {});
        await teacherExams();
      });
    }
  }

  function questionEditor(parent, questions, save) {
    const form = node(parent, 'form');
    const list = node(form, 'div');
    const fields = new Map();
    const add = (question = {}) => {
      const group = node(list, 'fieldset');
      node(group, 'legend', 'Question');
      const text = field(group, 'Question text', 'text');
      const options = field(group, 'Options, one per line', 'textarea');
      const correct = field(group, 'Correct option number', 'number');
      const marks = field(group, 'Marks', 'number');
      correct.min = 1;
      marks.min = 1;
      marks.max = 100;
      text.value = question.text ?? '';
      options.value = question.options?.join('\n') ?? '';
      correct.value = question.correct == null ? '' : question.correct + 1;
      marks.value = question.marks ?? 1;
      fields.set(group, { text, options, correct, marks });
      button(group, 'Move up', () => {
        if (group.previousElementSibling) list.insertBefore(group, group.previousElementSibling);
      });
      button(group, 'Move down', () => {
        if (group.nextElementSibling) list.insertBefore(group.nextElementSibling, group);
      });
      button(group, 'Remove question', () => {
        fields.delete(group);
        group.remove();
      });
    };
    questions.forEach(add);
    button(form, 'Add question', () => add());
    submitButton(form, 'Save questions', () => save([...list.children].map(group => {
      const row = fields.get(group);
      return {
        text: row.text.value,
        options: row.options.value.split('\n').map(line => line.trim()).filter(Boolean),
        correct: Number(row.correct.value) - 1,
        marks: Number(row.marks.value)
      };
    })));
  }

  async function adminExams() {
    const [exams, result] = await Promise.all([api('/official-exams'), api('/courses')]);
    const courses = new Map((result.data || []).map(course => [String(course.id), course.title]));
    content.replaceChildren();
    const search = field(content, 'Search exams, teachers or courses', 'search', false);
    const filter = node(node(content, 'label', 'Status'), 'select');
    for (const state of ['All', 'Scheduled', 'Open', 'Closed', 'Published']) node(filter, 'option', state);
    const list = node(content, 'div');
    const render = () => {
      list.replaceChildren();
      for (const exam of exams) {
        const course = courses.get(String(exam.course_id)) || 'Course ' + exam.course_id;
        const status = exam.published ? 'Published' : Date.now() < Date.parse(exam.opens_at)
          ? 'Scheduled' : Date.now() < Date.parse(exam.closes_at) ? 'Open' : 'Closed';
        if (filter.value !== 'All' && filter.value !== status) continue;
        if (![exam.title, exam.teacher_name, course].join(' ').toLowerCase().includes(search.value.trim().toLowerCase())) continue;
        const section = node(list, 'section');
        const path = '/official-exams/' + exam.id;
        node(section, 'h3', exam.title);
        node(section, 'p', course + ' · ' + exam.teacher_name + ' · ' + status);
        node(section, 'p', new Date(exam.opens_at).toLocaleString() + ' – ' + new Date(exam.closes_at).toLocaleString());
        const detail = node(section, 'div');
        button(section, 'View examination', async () => {
          const data = await api(path);
          detail.replaceChildren();
          node(detail, 'p', data.questions.length + ' questions · ' + data.total + ' marks · ' + data.attempts.length + ' attempts');
          const participants = node(detail, 'ul');
          for (const attempt of data.attempts) {
            const state = attempt.submitted_at ? 'Submitted · ' + attempt.score + ' / ' + data.total
              : Date.now() >= Date.parse(attempt.expires_at) ? 'Expired' : 'In progress';
            node(participants, 'li', attempt.student_name + ' · ' + state + ' · Started ' + new Date(attempt.started_at).toLocaleString());
          }
          if (data.editable) button(detail, 'Edit questions', () => {
            const editor = node(detail, 'div');
            questionEditor(editor, data.questions, async questions => {
              await api(path + '/questions', questions, 'PUT');
              editor.remove();
              message.textContent = 'Questions saved.';
            });
          });
        });
        if (status === 'Closed') button(section, 'Publish results', async () => {
          await api(path + '/publish', {});
          await adminExams();
          message.textContent = 'Results published.';
        });
      }
      if (!list.children.length) node(list, 'p', 'No examinations match these filters.');
    };
    search.addEventListener('input', render);
    filter.addEventListener('change', render);
    render();
  }

  button(panel.querySelector('[data-controls]'), 'Load ' + (mode.endsWith('exams') ? 'official examinations' : 'assignment work'),
    { 'student-exams': studentExams, 'teacher-exams': teacherExams, 'admin-exams': adminExams,
      'student-assignments': studentAssignments, 'teacher-assignments': teacherAssignments }[mode]);
})();

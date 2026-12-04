function showDashboardAdmin() {
  try {
    const user = JSON.parse(localStorage.getItem('admin_user') || 'null');
    if (user && user.role === 'admin') {
      document.getElementById('dashboard-admin-name').textContent = user.name || 'Administrator';
      document.getElementById('dashboard-admin-email').textContent = user.email || '';
    }
  } catch {
    // Keep the default label when the stored profile cannot be read.
  }
}

function setDashboardStatus(id, text, healthy) {
  const badge = document.getElementById(id);
  badge.textContent = text;
  badge.classList.remove('badge-info', 'badge-success', 'badge-warning');
  badge.classList.add(healthy ? 'badge-success' : 'badge-warning');
}

async function loadDashboardDatabaseStatus() {
  try {
    const response = await fetch('/api/health');
    if (!response.ok) throw new Error('Health request failed');
    const { database } = await response.json();
    if (database?.connected === true) {
      setDashboardStatus('dashboard-database-status', 'PostgreSQL connected', true);
    } else if (database?.connected === false) {
      setDashboardStatus('dashboard-database-status', 'Local storage fallback', false);
    } else {
      setDashboardStatus('dashboard-database-status', 'Status unavailable', false);
    }
  } catch {
    setDashboardStatus('dashboard-database-status', 'Status unavailable', false);
  }
}

document.addEventListener('DOMContentLoaded', async () => {
  if (!getAdminToken()) return;
  showDashboardAdmin();
  void loadDashboardDatabaseStatus();
  try {
    const res = await adminFetch('/stats');
    const available = Boolean(res.success && res.data);
    setDashboardStatus('dashboard-api-status', available ? 'Admin API reachable' : 'Admin API unavailable', available);
    setDashboardStatus('dashboard-role-status', available ? 'Admin access verified' : 'Status unavailable', available);
    if (res.success && res.data) {
      const d = res.data;
      document.getElementById('stat-students').innerText = d.total_students || 0;
      document.getElementById('stat-teachers').innerText = d.total_teachers || 0;
      document.getElementById('stat-courses').innerText = d.published_courses || 0;
      document.getElementById('stat-enrollments').innerText = d.total_enrollments || 0;
      document.getElementById('stat-submissions').textContent = d.total_submissions ?? '—';
      document.getElementById('stat-pending-evaluations').textContent = d.pending_evaluations ?? '—';

      const tbody = document.getElementById('recent-courses-table');
      if (d.recent_courses && d.recent_courses.length > 0) {
        tbody.innerHTML = d.recent_courses.map(c => `
          <tr>
            <td style="font-weight: 600;">${escapeHTML(c.title)}</td>
            <td>${escapeHTML(c.category)}</td>
            <td>${escapeHTML(c.instructor || 'Staff')}</td>
            <td>
              <span class="badge ${c.status === 'published' ? 'badge-success' : 'badge-warning'}">
                ${escapeHTML(c.status)}
              </span>
            </td>
          </tr>
        `).join('');
      } else {
        tbody.innerHTML = '<tr><td colspan="4" style="text-align: center;">No courses recorded yet.</td></tr>';
      }
    }
  } catch (err) {
    setDashboardStatus('dashboard-api-status', 'Admin API unavailable', false);
    setDashboardStatus('dashboard-role-status', 'Status unavailable', false);
    console.error('Failed to load dashboard metrics:', err);
  }
});

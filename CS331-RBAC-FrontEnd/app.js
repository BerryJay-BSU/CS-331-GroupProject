// DATABASE / STATE SIMULATION

let activePermissions = [];
let permissionsCatalog = [];
let roles = [];
let users = [];
let resources = [];
let auditLogs = [];
let currentUser = null; // null when logged out

// API Request Helper
async function api(path, method = 'GET', body) {
  const options = {
    method,
    credentials: 'same-origin',
    cache: 'no-store'
  };

  if (method !== 'GET') {
    options.headers = {
      'Content-Type': 'application/json',
      'X-RBAC-Request': '1'
    };
    options.body = JSON.stringify(body ?? {});
  }

  let response;
  try {
    response = await fetch(path, options);
  } catch (err) {
    throw new Error('Cannot reach Java. Keep RbacServer running.');
  }

  const data = await response.json();
  if (!response.ok) {
    const error = new Error(data.error || 'Request failed.');
    error.status = response.status;
    throw error;
  }
  return data;
}

// Fetch Latest Server State & Re-render UI
async function refreshState() {
  hideAlert();
  const state = await api('/api/state');
  currentUser = state.currentUser;
  activePermissions = state.permissions || [];
  permissionsCatalog = state.permissionsCatalog || [];
  roles = state.roles || [];
  users = state.users || [];
  resources = state.resources || [];
  auditLogs = state.auditLogs || [];

  renderAll();
}



// Permission & Access Helpers
function hasPermission(code) {
  return !!currentUser && activePermissions.includes(code);
}

function canEditResource(resource) {
  return hasPermission(resource.viewPermission) && hasPermission(resource.editPermission);
}

// UI Alert Helper
function showAlert(message, isError = true) {
  const alertBox = document.getElementById('alertBox');
  if (!alertBox) return;
  alertBox.textContent = message;
  alertBox.className = isError ? 'alert error' : 'alert success';
  alertBox.style.display = 'block';
}

function hideAlert() {
  const alertBox = document.getElementById('alertBox');
  if (alertBox) alertBox.style.display = 'none';
}

// HTML Escaping Utility
function escapeHtml(text) {
  if (text === null || text === undefined) return '';
  return String(text)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;');
}

// Authentication Handlers
async function handleLogin(event) {
  event.preventDefault();
  const usernameInput = document.getElementById('username');
  const passwordInput = document.getElementById('password');

  try {
    await api('/api/login', 'POST', {
      username: usernameInput.value.trim(),
      password: passwordInput.value // Preserve password whitespace
    });
    passwordInput.value = '';
    await refreshState();
  } catch (error) {
    showAlert(error.message);
  }
}

async function handleLogout() {
  try {
    await api('/api/logout', 'POST', {});
    closeModal();
    await refreshState();
  } catch (error) {
    showAlert(error.message);
  }
}

function fillDemo(username, password) {
  const usernameInput = document.getElementById('username');
  const passwordInput = document.getElementById('password');
  if (usernameInput) usernameInput.value = username;
  if (passwordInput) passwordInput.value = password;
}

// Navigation & Tab Management
function setupNavigation() {
  const navButtons = document.querySelectorAll('.sidebar .nav-btn');
  navButtons.forEach(btn => {
    btn.onclick = () => {
      const targetTab = btn.getAttribute('data-tab');
      navButtons.forEach(b => b.classList.remove('active'));
      btn.classList.add('active');

      document.querySelectorAll('.tab-pane').forEach(pane => {
        pane.classList.remove('active');
      });

      const activePane = document.getElementById(targetTab);
      if (activePane) activePane.classList.add('active');

      // Refresh state on tab change to ensure data freshness
      refreshState().catch(err => showAlert(err.message));
    };
  });
}

// User Administration Handlers
async function handleCreateUser(event) {
  event.preventDefault();
  const usernameInput = document.getElementById('newUsername');
  const passwordInput = document.getElementById('newPassword');
  const roleSelect = document.getElementById('newUserRole');

  const username = usernameInput.value.trim();
  const password = passwordInput.value;
  const roleId = Number(roleSelect.value);

  try {
    await api('/api/users', 'POST', { username, password, roleId });
    document.getElementById('createUserForm').reset();
    await refreshState();
  } catch (error) {
    showAlert(error.message);
  }
}

async function handleAssignRole(userId, selectElement) {
  const roleId = Number(selectElement.value);
  try {
    await api(`/api/users/${userId}/role`, 'PUT', { roleId });
    await refreshState();
  } catch (error) {
    showAlert(error.message);
  }
}

// Role Administration Handlers
async function handleCreateRole(event) {
  event.preventDefault();
  const nameInput = document.getElementById('newRoleName');
  const checkboxes = document.querySelectorAll('input[name="newPermissionCode"]:checked');
  
  const name = nameInput.value.trim();
  const permissions = Array.from(checkboxes).map(cb => cb.value);

  try {
    await api('/api/roles', 'POST', { name, permissions });
    document.getElementById('createRoleForm').reset();
    await refreshState();
  } catch (error) {
    showAlert(error.message);
  }
}

function openEditRoleModal(roleId) {
  const role = roles.find(r => r.id === roleId);
  if (!role) return;

  document.getElementById('editRoleId').value = role.id;
  document.getElementById('editRoleNameLabel').textContent = `Role: ${role.name}`;

  const container = document.getElementById('editRolePermissionsList');
  container.innerHTML = permissionsCatalog.map(perm => {
    const isChecked = (role.permissions || []).includes(perm.code);
    return `
      <label class="checkbox-label">
        <input type="checkbox" name="editPermissionCode" value="${escapeHtml(perm.code)}" ${isChecked ? 'checked' : ''}>
        <strong>${escapeHtml(perm.code)}</strong> - ${escapeHtml(perm.description)}
      </label>
    `;
  }).join('');

  document.getElementById('editRoleModal').classList.add('active');
}

function closeModal() {
  const modal = document.getElementById('editRoleModal');
  if (modal) modal.classList.remove('active');
}

async function handleSaveRolePermissions(event) {
  event.preventDefault();
  const roleId = Number(document.getElementById('editRoleId').value);
  const checkboxes = document.querySelectorAll('input[name="editPermissionCode"]:checked');
  const permissions = Array.from(checkboxes).map(cb => cb.value);

  try {
    await api(`/api/roles/${roleId}/permissions`, 'PUT', { permissions });
    closeModal();
    await refreshState();
  } catch (error) {
    showAlert(error.message);
  }
}

// Resource Handlers
function showEditResource(resourceId) {
  const displayEl = document.getElementById(`resource-view-${resourceId}`);
  const editEl = document.getElementById(`resource-edit-${resourceId}`);
  if (displayEl && editEl) {
    displayEl.style.display = 'none';
    editEl.style.display = 'block';
  }
}

function cancelEditResource(resourceId) {
  const displayEl = document.getElementById(`resource-view-${resourceId}`);
  const editEl = document.getElementById(`resource-edit-${resourceId}`);
  if (displayEl && editEl) {
    displayEl.style.display = 'block';
    editEl.style.display = 'none';
  }
}

async function saveResource(resourceId) {
  const textarea = document.getElementById(
      `textarea-resource-${resourceId}`);

  if (!textarea) return;

  try {
    await api(`/api/resources/${resourceId}`, 'PUT', {
      content: textarea.value
    });

    await refreshState();
  } catch (error) {
    try {
      await refreshState();
    } catch {
      // Keep the original save error available.
    }

    // Display after refreshing so it stays visible.
    showAlert(error.message);
  }
}

// UI Rendering Logic
function renderAll() {
  renderSessionHeader();
  renderNavigationVisibility();
  renderResources();
  renderUserManagement();
  renderRoleManagement();
  renderAuditLogs();
}

function renderSessionHeader() {
  const userStatusBar = document.getElementById('userStatusBar');
  const signedOutState = document.getElementById('authSignedOutState');
  const signedInState = document.getElementById('authSignedInState');

  if (currentUser) {
    userStatusBar.innerHTML = `
      <span class="status-indicator online">● Signed In</span>
      <span>${escapeHtml(currentUser.username)} (${escapeHtml(currentUser.roleName || 'No Role')})</span>
    `;

    if (signedOutState) signedOutState.classList.add('hidden-state');
    if (signedInState) {
      signedInState.classList.remove('hidden-state');
      document.getElementById('sessUsername').textContent = currentUser.username;
      document.getElementById('sessUserId').textContent = currentUser.id;
      
      const roleBadge = document.getElementById('sessRole');
      roleBadge.textContent = currentUser.roleName || 'Unassigned';

      const permContainer = document.getElementById('sessPermissions');
      permContainer.innerHTML = activePermissions.length > 0
        ? activePermissions.map(p => `<span class="perm-tag">${escapeHtml(p)}</span>`).join('')
        : '<em>No permissions granted</em>';
    }
  } else {
    userStatusBar.innerHTML = `
      <span class="status-indicator">● Signed Out</span>
      <span class="status-muted-text">Please log in</span>
    `;
    if (signedOutState) signedOutState.classList.remove('hidden-state');
    if (signedInState) signedInState.classList.add('hidden-state');
  }
}

function renderNavigationVisibility() {
  const usersNavBtn = document.querySelector('.sidebar .nav-btn[data-tab="tab-users"]');
  const rolesNavBtn = document.querySelector('.sidebar .nav-btn[data-tab="tab-roles"]');
  const logsNavBtn = document.querySelector('.sidebar .nav-btn[data-tab="tab-logs"]');

  if (usersNavBtn) {
    hasPermission('users.manage') ? usersNavBtn.classList.remove('nav-hidden') : usersNavBtn.classList.add('nav-hidden');
  }
  if (rolesNavBtn) {
    hasPermission('roles.manage') ? rolesNavBtn.classList.remove('nav-hidden') : rolesNavBtn.classList.add('nav-hidden');
  }
  if (logsNavBtn) {
    hasPermission('roles.manage') ? logsNavBtn.classList.remove('nav-hidden') : logsNavBtn.classList.add('nav-hidden');
  }
}

function renderResources() {
  const grid = document.getElementById('resourceGrid');
  if (!grid) return;

  if (!currentUser) {
    grid.innerHTML = '<p class="text-muted">Please sign in to view authorized resources.</p>';
    return;
  }

  if (resources.length === 0) {
    grid.innerHTML = '<p class="text-muted">No accessible resources for your current account grants.</p>';
    return;
  }

  grid.innerHTML = resources.map(res => {
    const canEdit = canEditResource(res);
    return `
      <div class="card resource-card">
        <h3>${escapeHtml(res.title)}</h3>
        <p class="resource-meta">Required: <code>${escapeHtml(res.viewPermission)}</code> ${res.editPermission ? `| <code>${escapeHtml(res.editPermission)}</code>` : ''}</p>
        
        <div id="resource-view-${res.id}">
          <div class="resource-content-box">${escapeHtml(res.content || '')}</div>
          ${canEdit ? `<button class="btn btn-secondary btn-sm mt-half" onclick="showEditResource(${res.id})">Edit Content</button>` : ''}
        </div>

        ${canEdit ? `
          <div id="resource-edit-${res.id}" style="display:none;" class="mt-half">
            <textarea id="textarea-resource-${res.id}" maxlength="12000" class="form-control" rows="5">${escapeHtml(res.content || '')}</textarea>
            <div class="mt-half">
              <button class="btn btn-primary btn-sm" onclick="saveResource(${res.id})">Save Changes</button>
              <button class="btn btn-secondary btn-sm" onclick="cancelEditResource(${res.id})">Cancel</button>
            </div>
          </div>
        ` : ''}
      </div>
    `;
  }).join('');
}

function renderUserManagement() {
  const tableBody = document.getElementById('usersTableBody');
  const roleSelect = document.getElementById('newUserRole');
  if (!tableBody || !hasPermission('users.manage')) return;

  // Render Role Options for Create User Form
  if (roleSelect) {
    roleSelect.innerHTML = roles.map(r => `<option value="${r.id}">${escapeHtml(r.name)}</option>`).join('');
  }

  // Render Users Table
  tableBody.innerHTML = users.map(u => {
    const roleOptions = roles.map(r => `
      <option value="${r.id}" ${r.id === u.roleId ? 'selected' : ''}>${escapeHtml(r.name)}</option>
    `).join('');

    return `
      <tr>
        <td>${u.id}</td>
        <td>${escapeHtml(u.username)}</td>
        <td><span class="badge">${escapeHtml(u.roleName || 'Unassigned')}</span></td>
        <td>
          <select onchange="handleAssignRole(${u.id}, this)" class="select-sm">
            ${roleOptions}
          </select>
        </td>
      </tr>
    `;
  }).join('');
}

function renderRoleManagement() {
  const tableBody = document.getElementById('rolesTableBody');
  const catalogContainer = document.getElementById('newRolePermissionsList');
  if (!tableBody || !hasPermission('roles.manage')) return;

  // Render Permission Checkboxes for Create Role Form
  if (catalogContainer) {
    catalogContainer.innerHTML = permissionsCatalog.map(perm => `
      <label class="checkbox-label">
        <input type="checkbox" name="newPermissionCode" value="${escapeHtml(perm.code)}">
        <strong>${escapeHtml(perm.code)}</strong> - ${escapeHtml(perm.description)}
      </label>
    `).join('');
  }

  // Render Roles Table
  tableBody.innerHTML = roles.map(r => {
    const permTags = (r.permissions || []).map(p => `<span class="perm-tag">${escapeHtml(p)}</span>`).join(' ');
    return `
      <tr>
        <td>${r.id}</td>
        <td>${escapeHtml(r.name)}</td>
        <td>${permTags || '<em>None</em>'}</td>
        <td>
          <button class="btn btn-secondary btn-sm" onclick="openEditRoleModal(${r.id})">Edit Grants</button>
        </td>
      </tr>
    `;
  }).join('');
}

function renderAuditLogs() {
  const logBox = document.getElementById('auditLogBox');
  if (!logBox) return;

  if (!hasPermission('roles.manage')) {
    logBox.innerHTML = '<p class="text-muted">Access Denied. Viewing security audit log history requires <code>roles.manage</code>.</p>';
    return;
  }

  if (auditLogs.length === 0) {
    logBox.innerHTML = '<p class="text-muted">No audit events recorded.</p>';
    return;
  }

  logBox.innerHTML = auditLogs.map(entry => {
    const statusClass = entry.status === 'SUCCESS' ? 'log-success' : 'log-denied';
    return `<div class="log-entry ${statusClass}">${escapeHtml(entry.line)}</div>`;
  }).join('');
}

// Global Initialization
document.addEventListener('DOMContentLoaded', () => {
  setupNavigation();
  refreshState().catch(error => showAlert(error.message));
});

async function handleRefresh(button) {
  const originalText = button.textContent;

  button.disabled = true;
  button.textContent = 'Refreshing...';
  hideAlert();

  try {
    await refreshState();
    showAlert('Access and data refreshed.', false);
  } catch (error) {
    try {
      await refreshState();
    } catch {
      // Preserve the original save error.
    }
    showAlert(error.message);
  } finally {
    button.disabled = false;
    button.textContent = originalText;
  }
}
// DATABASE / STATE SIMULATION
const permissionsCatalog = [
  { code: 'users.manage', description: 'Create accounts, list accounts, and assign roles' },
  { code: 'roles.manage', description: 'Create roles, select permissions, and edit role permissions' },
  { code: 'general.view', description: 'View the general information page' },
  { code: 'general.edit', description: 'Edit the general information page' },
  { code: 'staff.view', description: 'View the staff notes page' },
  { code: 'staff.edit', description: 'Edit the staff notes page' }
];

let roles = [
  { id: 1, name: 'Admin', permissions: ['users.manage', 'roles.manage', 'general.view', 'general.edit', 'staff.view', 'staff.edit'] },
  { id: 2, name: 'Developer', permissions: ['general.view', 'general.edit', 'staff.view', 'staff.edit'] },
  { id: 3, name: 'User', permissions: ['general.view'] }
];

let users = [
  { id: 1, username: 'admin_demo', password: 'AdminDemo331!', roleId: 1 },
  { id: 2, username: 'developer_demo', password: 'DeveloperDemo331!', roleId: 2 },
  { id: 3, username: 'user_demo', password: 'UserDemo331!', roleId: 3 }
];

let resources = [
  {
    id: 1,
    title: 'General information',
    content: 'Welcome to C-Smooth LLC. This page contains fictional company announcements.',
    viewPermission: 'general.view',
    editPermission: 'general.edit'
  },
  {
    id: 2,
    title: 'Staff notes',
    content: 'Fictional internal notes: prepare the RBAC demonstration and review the project schedule.',
    viewPermission: 'staff.view',
    editPermission: 'staff.edit'
  }
];

let auditLogs = [];
let currentUser = null; // null when logged out

// INITIALIZATION
document.addEventListener('DOMContentLoaded', () => {
  setupNavigation();
  logAction('SYSTEM', 'RBAC Application initialized. Ready for authentication.');
  renderAll();
});

// NAVIGATION & TABS
function setupNavigation() {
  const navBtns = document.querySelectorAll('.nav-btn');
  navBtns.forEach(btn => {
    btn.addEventListener('click', () => {
      navBtns.forEach(b => b.classList.remove('active'));
      btn.classList.add('active');

      const targetTab = btn.getAttribute('data-tab');
      document.querySelectorAll('.tab-pane').forEach(pane => {
        pane.classList.remove('active');
      });
      document.getElementById(targetTab).classList.add('active');
      
      // Clear alert on tab switch
      hideAlert();
    });
  });
}

// LOGGING (log.txt)
function logAction(actor, message, status = 'SUCCESS') {
  const timestamp = new Date().toISOString().replace('T', ' ').substring(0, 19);
  const logLine = `[${timestamp}] [ACTOR: ${actor}] [${status}] ${message}`;
  auditLogs.unshift({ line: logLine, status });
  renderLogs();
}

function renderLogs() {
  const container = document.getElementById('auditLogBox');
  if (!container) return;
  container.innerHTML = auditLogs.map(log => {
    const cls = log.status === 'DENIED' ? 'denied' : (log.status === 'SUCCESS' ? 'success' : '');
    return `<div class="log-entry ${cls}">${escapeHtml(log.line)}</div>`;
  }).join('');
}

// PERMISSION HELPERS
function getUserPermissions(user) {
  if (!user) return new Set();
  const role = roles.find(r => r.id === user.roleId);
  return role ? new Set(role.permissions) : new Set();
}

function hasPermission(permissionCode) {
  if (!currentUser) return false;
  const perms = getUserPermissions(currentUser);
  return perms.has(permissionCode);
}

// RENDERING
function renderAll() {
  updateNavTabVisibility();
  renderHeaderStatus();
  renderAuthPane();
  renderResourcesPane();
  renderUsersPane();
  renderRolesPane();
}

function renderHeaderStatus() {
  const statusEl = document.getElementById('userStatusBar');
  if (currentUser) {
    const role = roles.find(r => r.id === currentUser.roleId);
    const roleName = role ? role.name : 'Unknown';
    statusEl.innerHTML = `
      <span class="status-indicator status-pill-logged-in">
        ● Logged in: <strong>${escapeHtml(currentUser.username)}</strong>
      </span>
      <span class="badge badge-${roleName.toLowerCase()}">${escapeHtml(roleName)}</span>
    `;
  } else {
    statusEl.innerHTML = `
      <span class="status-indicator">● Signed Out</span>
      <span style="font-size:0.85rem; color:var(--text-muted);">Please log in</span>
    `;
  }
}

function renderAuthPane() {
  const signedOutState = document.getElementById('authSignedOutState');
  const signedInState = document.getElementById('authSignedInState');

  if (currentUser) {
    signedOutState.style.display = 'none';
    signedInState.style.display = 'block';

    const role = roles.find(r => r.id === currentUser.roleId);
    document.getElementById('sessUsername').textContent = currentUser.username;
    document.getElementById('sessUserId').textContent = currentUser.id;
    document.getElementById('sessRole').textContent = role ? role.name : 'None';

    const perms = getUserPermissions(currentUser);
    const permsContainer = document.getElementById('sessPermissions');
    permsContainer.innerHTML = Array.from(perms).map(p => `<span class="perm-tag">${p}</span>`).join('') || '<em>No permissions assigned</em>';
  } else {
    signedOutState.style.display = 'block';
    signedInState.style.display = 'none';
  }
}

function renderResourcesPane() {
  const grid = document.getElementById('resourceGrid');
  if (!currentUser) {
    grid.innerHTML = `<div class="empty-state-message">Log in to view accessible resources.</div>`;
    return;
  }

  const perms = getUserPermissions(currentUser);
  const viewableResources = resources.filter(res => perms.has(res.viewPermission));

  if (viewableResources.length === 0) {
    grid.innerHTML = `<div class="empty-state-message">No resource view permissions granted for your current role (${roles.find(r=>r.id===currentUser.roleId)?.name}).</div>`;
    return;
  }

  grid.innerHTML = viewableResources.map(res => {
    const canEdit = perms.has(res.editPermission);
    return `
      <div class="card" style="margin-bottom:0; display:flex; flex-direction:column; justify-content:space-between;">
        <div>
          <div style="display:flex; justify-content:space-between; align-items:flex-start; margin-bottom:0.5rem;">
            <h3 style="margin:0; font-size:1.1rem;">${escapeHtml(res.title)}</h3>
            <span class="badge" style="background:#f1f5f9; color:#475569;">ID: ${res.id}</span>
          </div>
          <p id="resContentDisplay_${res.id}" style="color:var(--text-main); font-size:0.9rem; line-height:1.5; white-space:pre-wrap;">${escapeHtml(res.content)}</p>
          <div id="resEditContainer_${res.id}" style="display:none; margin-top:0.5rem;">
            <textarea id="resEditTextArea_${res.id}" rows="4" style="margin-bottom:0.5rem;">${escapeHtml(res.content)}</textarea>
            <div style="display:flex; gap:0.5rem; justify-content:flex-end;">
              <button class="btn btn-sm" style="background:var(--border);" onclick="cancelEditResource(${res.id})">Cancel</button>
              <button class="btn btn-primary btn-sm" onclick="saveResource(${res.id})">Save Content</button>
            </div>
          </div>
        </div>
        <div style="margin-top:1rem; padding-top:0.75rem; border-top:1px solid var(--border); display:flex; justify-content:space-between; align-items:center;">
          <div style="font-size:0.75rem; color:var(--text-muted);">
            View: <code>${res.viewPermission}</code><br>Edit: <code>${res.editPermission}</code>
          </div>
          ${canEdit ? `
            <button id="resEditBtn_${res.id}" class="btn btn-primary btn-sm" onclick="showEditResource(${res.id})">Edit</button>
          ` : `
            <button class="btn btn-sm" style="background:#e2e8f0; color:#94a3b8; cursor:not-allowed;" title="Requires ${res.editPermission}">Edit Denied</button>
          `}
        </div>
      </div>
    `;
  }).join('');
}

function renderUsersPane() {
  const tbody = document.getElementById('usersTableBody');
  const roleSelect = document.getElementById('newUserRole');

  if (!currentUser || !hasPermission('users.manage')) {
    tbody.innerHTML = `<tr><td colspan="4" style="text-align:center; color:var(--text-muted); padding:2rem;">Access Denied. Required permission: <code>users.manage</code></td></tr>`;
    roleSelect.innerHTML = `<option value="">Access Denied</option>`;
    return;
  }

  // Populate Users Table
  tbody.innerHTML = users.map(u => {
    const role = roles.find(r => r.id === u.roleId);
    const roleOptions = roles.map(r => `
      <option value="${r.id}" ${r.id === u.roleId ? 'selected' : ''}>${escapeHtml(r.name)}</option>
    `).join('');

    return `
      <tr>
        <td>${u.id}</td>
        <td><strong>${escapeHtml(u.username)}</strong></td>
        <td><span class="badge badge-${(role?.name || '').toLowerCase()}">${escapeHtml(role?.name || 'Unassigned')}</span></td>
        <td>
          <div style="display:flex; gap:0.5rem; align-items:center;">
            <select style="width:auto; padding:0.25rem 0.5rem; font-size:0.8rem;" onchange="handleAssignRole(${u.id}, this.value)">
              ${roleOptions}
            </select>
          </div>
        </td>
      </tr>
    `;
  }).join('');

  // Populate Role Select Box for New User Form
  roleSelect.innerHTML = roles.map(r => `<option value="${r.id}">${escapeHtml(r.name)}</option>`).join('');
}

function renderRolesPane() {
  const tbody = document.getElementById('rolesTableBody');
  const newPermsContainer = document.getElementById('newRolePermissionsList');

  if (!currentUser || !hasPermission('roles.manage')) {
    tbody.innerHTML = `<tr><td colspan="4" style="text-align:center; color:var(--text-muted); padding:2rem;">Access Denied. Required permission: <code>roles.manage</code></td></tr>`;
    newPermsContainer.innerHTML = `<em style="color:var(--text-muted);">Access Denied</em>`;
    return;
  }

  // Populate Roles Table
  tbody.innerHTML = roles.map(r => {
    const permTags = r.permissions.map(p => `<span class="perm-tag">${p}</span>`).join(' ') || '<em style="color:var(--text-muted);">None</em>';
    return `
      <tr>
        <td>${r.id}</td>
        <td><strong>${escapeHtml(r.name)}</strong></td>
        <td><div class="perm-tag-list">${permTags}</div></td>
        <td>
          <button class="btn btn-primary btn-sm" onclick="openEditRoleModal(${r.id})">Edit Permissions</button>
        </td>
      </tr>
    `;
  }).join('');

  // Populate New Role Checkboxes
  newPermsContainer.innerHTML = permissionsCatalog.map(p => `
    <label class="checkbox-item">
      <input type="checkbox" name="newPerms" value="${p.code}">
      <div>
        <strong>${p.code}</strong><br>
        <small style="color:var(--text-muted);">${escapeHtml(p.description)}</small>
      </div>
    </label>
  `).join('');
}

// HANDLERS & ACTIONS

function fillDemo(username, password) {
  document.getElementById('username').value = username;
  document.getElementById('password').value = password;
}

function handleLogin(e) {
  e.preventDefault();
  const uInput = document.getElementById('username').value.trim();
  const pInput = document.getElementById('password').value.trim();

  const user = users.find(u => u.username === uInput && u.password === pInput);

  if (user) {
    currentUser = user;
    logAction(user.username, `Successfully authenticated (User ID: ${user.id}).`);
    hideAlert();
    renderAll();
  } else {
    logAction(uInput || 'UNKNOWN', `Failed authentication attempt. Invalid credentials.`, 'DENIED');
    showAlert('Invalid username or password.');
  }
}

function handleLogout() {
  if (currentUser) {
    logAction(currentUser.username, 'User signed out.');
  }
  currentUser = null;
  hideAlert();

  // Reset active tab to authentication tab if currently on a restricted view
  const activeBtn = document.querySelector('.nav-btn.active');
  const activeTab = activeBtn ? activeBtn.getAttribute('data-tab') : '';
  if (['tab-users', 'tab-roles', 'tab-logs'].includes(activeTab)) {
    document.querySelectorAll('.nav-btn').forEach(b => b.classList.remove('active'));
    document.querySelectorAll('.tab-pane').forEach(p => p.classList.remove('active'));
    const authBtn = document.querySelector('.nav-btn[data-tab="tab-auth"]');
    if (authBtn) authBtn.classList.add('active');
    const authPane = document.getElementById('tab-auth');
    if (authPane) authPane.classList.add('active');
  }

  renderAll();
}

// Resource Edits
function showEditResource(id) {
  document.getElementById(`resContentDisplay_${id}`).style.display = 'none';
  document.getElementById(`resEditContainer_${id}`).style.display = 'block';
  document.getElementById(`resEditBtn_${id}`).style.display = 'none';
}

function cancelEditResource(id) {
  document.getElementById(`resContentDisplay_${id}`).style.display = 'block';
  document.getElementById(`resEditContainer_${id}`).style.display = 'none';
  const btn = document.getElementById(`resEditBtn_${id}`);
  if (btn) btn.style.display = 'inline-flex';
}

function saveResource(id) {
  const resource = resources.find(r => r.id === id);
  if (!resource) return;

  // Check both view and edit permissions
  const perms = getUserPermissions(currentUser);
  if (!perms.has(resource.viewPermission) || !perms.has(resource.editPermission)) {
    logAction(currentUser.username, `Denied edit access to Resource ID ${id} (${resource.title}). Missing required permissions.`, 'DENIED');
    showAlert('Access denied: You do not have permission to edit this resource.');
    return;
  }

  const newText = document.getElementById(`resEditTextArea_${id}`).value;
  resource.content = newText;
  logAction(currentUser.username, `Updated content for Resource ID ${id} (${resource.title}).`);
  cancelEditResource(id);
  renderResourcesPane();
}

// User Administration
function handleCreateUser(e) {
  e.preventDefault();
  if (!currentUser || !hasPermission('users.manage')) {
    logAction(currentUser?.username || 'ANONYMOUS', 'Attempted to create user without users.manage permission.', 'DENIED');
    showAlert('Access denied: Requires users.manage permission.');
    return;
  }

  const username = document.getElementById('newUsername').value.trim();
  const password = document.getElementById('newPassword').value.trim();
  const roleId = parseInt(document.getElementById('newUserRole').value, 10);

  if (users.some(u => u.username === username)) {
    showAlert('Username already exists.');
    return;
  }

  const newId = users.length ? Math.max(...users.map(u => u.id)) + 1 : 1;
  const newUser = { id: newId, username, password, roleId };
  users.push(newUser);

  logAction(currentUser.username, `Created user account '${username}' (ID: ${newId}) assigned to Role ID ${roleId}.`);
  document.getElementById('createUserForm').reset();
  hideAlert();
  renderUsersPane();
}

function handleAssignRole(userId, newRoleIdStr) {
  if (!currentUser || !hasPermission('users.manage')) {
    logAction(currentUser?.username || 'ANONYMOUS', `Attempted to change role for User ID ${userId} without users.manage permission.`, 'DENIED');
    showAlert('Access denied: Requires users.manage permission.');
    renderUsersPane();
    return;
  }

  const newRoleId = parseInt(newRoleIdStr, 10);
  const targetUser = users.find(u => u.id === userId);
  const targetRole = roles.find(r => r.id === newRoleId);

  if (targetUser && targetRole) {
    targetUser.roleId = newRoleId;
    logAction(currentUser.username, `Reassigned User '${targetUser.username}' (ID: ${userId}) to Role '${targetRole.name}' (ID: ${newRoleId}).`);
    
    // If updating current user's role, re-render header & perms immediately
    if (currentUser.id === targetUser.id) {
      renderHeaderStatus();
      renderAuthPane();
    }
    renderUsersPane();
    renderResourcesPane();
  }
}

// Role Administration
function handleCreateRole(e) {
  e.preventDefault();
  if (!currentUser || !hasPermission('roles.manage')) {
    logAction(currentUser?.username || 'ANONYMOUS', 'Attempted to create role without roles.manage permission.', 'DENIED');
    showAlert('Access denied: Requires roles.manage permission.');
    return;
  }

  const name = document.getElementById('newRoleName').value.trim();
  const checkedBoxes = document.querySelectorAll('input[name="newPerms"]:checked');
  const selectedPerms = Array.from(checkedBoxes).map(cb => cb.value);

  const newRoleId = roles.length ? Math.max(...roles.map(r => r.id)) + 1 : 1;
  roles.push({ id: newRoleId, name, permissions: selectedPerms });

  logAction(currentUser.username, `Created custom role '${name}' (ID: ${newRoleId}) with permissions: [${selectedPerms.join(', ')}].`);
  document.getElementById('createRoleForm').reset();
  hideAlert();
  renderRolesPane();
  renderUsersPane();
}

function openEditRoleModal(roleId) {
  const role = roles.find(r => r.id === roleId);
  if (!role) return;

  document.getElementById('editRoleId').value = role.id;
  document.getElementById('editRoleNameLabel').textContent = `Role: ${role.name}`;

  const container = document.getElementById('editRolePermissionsList');
  container.innerHTML = permissionsCatalog.map(p => {
    const isChecked = role.permissions.includes(p.code);
    return `
      <label class="checkbox-item">
        <input type="checkbox" name="editPerms" value="${p.code}" ${isChecked ? 'checked' : ''}>
        <div>
          <strong>${p.code}</strong><br>
          <small style="color:var(--text-muted);">${escapeHtml(p.description)}</small>
        </div>
      </label>
    `;
  }).join('');

  document.getElementById('editRoleModal').style.display = 'flex';
}

function closeModal() {
  document.getElementById('editRoleModal').style.display = 'none';
}

function handleSaveRolePermissions(e) {
  e.preventDefault();
  if (!currentUser || !hasPermission('roles.manage')) {
    logAction(currentUser?.username || 'ANONYMOUS', 'Attempted to edit role permissions without roles.manage permission.', 'DENIED');
    showAlert('Access denied: Requires roles.manage permission.');
    closeModal();
    return;
  }

  const roleId = parseInt(document.getElementById('editRoleId').value, 10);
  const role = roles.find(r => r.id === roleId);

  if (role) {
    const checkedBoxes = document.querySelectorAll('input[name="editPerms"]:checked');
    const selectedPerms = Array.from(checkedBoxes).map(cb => cb.value);
    role.permissions = selectedPerms;

    logAction(currentUser.username, `Updated permissions for Role '${role.name}' (ID: ${roleId}) to: [${selectedPerms.join(', ')}].`);
    closeModal();
    
    // Refresh components relying on role permissions
    if (currentUser.roleId === roleId) {
      renderAuthPane();
    }
    renderRolesPane();
    renderResourcesPane();
  }
}

// Utility Helpers
function showAlert(msg) {
  const alertBox = document.getElementById('alertBox');
  alertBox.textContent = msg;
  alertBox.style.display = 'block';
}

function hideAlert() {
  const alertBox = document.getElementById('alertBox');
  alertBox.style.display = 'none';
}

function escapeHtml(str) {
  if (!str) return '';
  return str.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/'/g, "&#039;");
}

function updateNavTabVisibility() {
  const navBtns = document.querySelectorAll('.nav-btn');
  navBtns.forEach(btn => {
    const tabId = btn.getAttribute('data-tab');
    if (tabId === 'tab-users' || tabId === 'tab-roles' || tabId === 'tab-logs') {
      if (currentUser) {
        btn.classList.remove('nav-hidden');
      } else {
        btn.classList.add('nav-hidden');
      }
    }
  });
}
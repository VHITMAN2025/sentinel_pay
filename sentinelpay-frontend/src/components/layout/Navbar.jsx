/**
 * Navbar.jsx — Top navigation bar (V4)
 *
 * Modern glassmorphism bar with adaptive dark/light styling,
 * clear typography, and accessible contrasts.
 */

import React, { useState, useEffect, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  AppBar, Toolbar, Typography, IconButton, Avatar,
  Menu, MenuItem, ListItemIcon, Divider, Box, Chip,
  Badge, Alert, Tooltip, Button,
} from '@mui/material';
import MenuIcon          from '@mui/icons-material/Menu';
import LogoutIcon        from '@mui/icons-material/Logout';
import PersonIcon        from '@mui/icons-material/Person';
import SecurityIcon      from '@mui/icons-material/Security';
import NotificationsIcon from '@mui/icons-material/Notifications';
import NotificationsActiveIcon from '@mui/icons-material/NotificationsActive';
import AdminPanelIcon    from '@mui/icons-material/AdminPanelSettings';
import CloseIcon         from '@mui/icons-material/Close';
import DarkModeIcon      from '@mui/icons-material/DarkMode';
import LightModeIcon     from '@mui/icons-material/LightMode';
import { useAuth }       from '../../context/AuthContext';
import { useAppState }   from '../../context/AppStateContext';
import { useTheme }      from '../../context/ThemeContext';
import { getAdminSupportRequests } from '../../api/adminApi';

export default function Navbar({ drawerWidth, onMenuClick }) {
  const { user, isAdmin, isBlocked, blockStatus, logout, globalError, clearGlobalError } = useAuth();
  const { unreadAlerts, clearAppState }                           = useAppState();
  const { mode, toggleTheme }                                     = useTheme();
  const navigate                                                  = useNavigate();
  const [anchorEl, setAnchorEl]                                   = useState(null);
  const [adminAlertsAnchor, setAdminAlertsAnchor]                 = useState(null);
  const [pendingAdminRequests, setPendingAdminRequests]           = useState([]);

  const fetchPendingAdminAlerts = useCallback(async () => {
    if (!isAdmin) return;
    try {
      const data = await getAdminSupportRequests();
      const pending = (data?.requests || []).filter((r) => r.status === 'PENDING');
      setPendingAdminRequests(pending);
    } catch {
      // Non-fatal in background poll
    }
  }, [isAdmin]);

  useEffect(() => {
    if (!isAdmin) {
      setPendingAdminRequests([]);
      return;
    }
    fetchPendingAdminAlerts();
    const timer = setInterval(fetchPendingAdminAlerts, 30_000);
    return () => clearInterval(timer);
  }, [isAdmin, fetchPendingAdminAlerts]);

  const handleMenuOpen  = (e) => setAnchorEl(e.currentTarget);
  const handleMenuClose = ()  => setAnchorEl(null);

  const handleProfile = () => { handleMenuClose(); navigate('/profile'); };
  const handleAdmin   = () => { handleMenuClose(); navigate('/admin'); };

  const handleLogout = () => {
    handleMenuClose();
    clearAppState();
    logout();
    navigate('/login', { replace: true });
  };

  const initials = user?.name
    ? user.name.split(' ').map((w) => w[0]).join('').toUpperCase().slice(0, 2)
    : '?';

  const isDark = mode === 'dark';

  return (
    <>
      <AppBar
        position="fixed"
        elevation={0}
        sx={{
          width: { md: `calc(100% - ${drawerWidth}px)` },
          ml:    { md: `${drawerWidth}px` },
          bgcolor: isDark ? 'rgba(17, 24, 39, 0.85)' : 'rgba(255, 255, 255, 0.85)',
          backdropFilter: 'blur(12px)',
          borderBottom: isDark ? '1px solid rgba(255, 255, 255, 0.08)' : '1px solid #e2e8f0',
          color: 'text.primary',
        }}
      >
        <Toolbar sx={{ minHeight: 64 }}>
          {/* Mobile hamburger */}
          <IconButton
            edge="start"
            onClick={onMenuClick}
            sx={{ mr: 2, display: { md: 'none' }, color: 'text.primary' }}
          >
            <MenuIcon />
          </IconButton>

          {/* Brand Shield & Title */}
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexGrow: 1 }}>
            <SecurityIcon sx={{ color: 'primary.main', fontSize: 28 }} />
            <Typography variant="h6" noWrap sx={{ fontWeight: 800, color: 'text.primary', letterSpacing: '-0.3px' }}>
              SentinelPay
            </Typography>
            <Typography
              variant="caption"
              sx={{
                display: { xs: 'none', sm: 'inline-block' },
                bgcolor: isDark ? 'rgba(99, 102, 241, 0.15)' : 'rgba(37, 99, 235, 0.1)',
                color: 'primary.main',
                px: 1, py: 0.25,
                borderRadius: 1,
                fontWeight: 700,
                fontSize: '0.6875rem',
                ml: 1,
              }}
            >
              REAL-TIME AI FRAUD DEFENSE
            </Typography>
          </Box>

          {/* Admin badge */}
          {isAdmin && (
            <Chip
              label="ADMIN"
              size="small"
              color="primary"
              sx={{
                mr: 1.5,
                fontWeight: 800,
                fontSize: '0.7rem',
                letterSpacing: '0.05em',
              }}
            />
          )}

          {/* Blocked user badge */}
          {isBlocked && (
            <Chip
              label="BLOCKED — CONTACT ADMIN ONLY"
              size="small"
              color="error"
              onClick={() => navigate('/support')}
              sx={{
                mr: 1.5,
                fontWeight: 800,
                fontSize: '0.7rem',
                letterSpacing: '0.04em',
              }}
            />
          )}

          {/* UPI ID chip */}
          {user?.upiId && (
            <Chip
              label={user.upiId}
              size="small"
              variant="outlined"
              sx={{
                mr: 1.5,
                fontWeight: 600,
                fontSize: '0.75rem',
                display: { xs: 'none', sm: 'flex' },
                borderColor: isDark ? 'rgba(255,255,255,0.15)' : 'rgba(0,0,0,0.15)',
              }}
            />
          )}

          {/* Dark/Light mode toggle */}
          <Tooltip title={isDark ? 'Switch to light mode' : 'Switch to dark mode'}>
            <IconButton
              onClick={toggleTheme}
              sx={{ mr: 0.5, color: 'text.secondary', '&:hover': { color: 'text.primary' } }}
              aria-label="toggle dark mode"
            >
              {isDark ? <LightModeIcon sx={{ color: '#fbbf24' }} /> : <DarkModeIcon />}
            </IconButton>
          </Tooltip>

          {/* Admin Request Notifications Bell */}
          {isAdmin && (
            <>
              <Tooltip title="Admin Request Notifications">
                <IconButton
                  sx={{ mr: 0.5, color: 'text.secondary', '&:hover': { color: 'primary.main' } }}
                  onClick={(e) => {
                    fetchPendingAdminAlerts();
                    setAdminAlertsAnchor(e.currentTarget);
                  }}
                  aria-label="admin notifications"
                >
                  <Badge badgeContent={pendingAdminRequests.length} color="warning" max={99}>
                    <NotificationsActiveIcon />
                  </Badge>
                </IconButton>
              </Tooltip>

              <Menu
                anchorEl={adminAlertsAnchor}
                open={Boolean(adminAlertsAnchor)}
                onClose={() => setAdminAlertsAnchor(null)}
                transformOrigin={{ horizontal: 'right', vertical: 'top' }}
                anchorOrigin={{ horizontal: 'right', vertical: 'bottom' }}
                PaperProps={{
                  elevation: 4,
                  sx: {
                    mt: 1.5,
                    width: 340,
                    maxHeight: 420,
                    borderRadius: 2.5,
                    border: isDark ? '1px solid rgba(255,255,255,0.08)' : '1px solid #e2e8f0',
                  },
                }}
              >
                <Box sx={{ px: 2, py: 1.5, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <Typography variant="subtitle2" fontWeight={800}>
                    Admin Notifications ({pendingAdminRequests.length})
                  </Typography>
                  <Chip label="PENDING" size="small" color="warning" sx={{ height: 20, fontWeight: 700 }} />
                </Box>
                <Divider />
                {pendingAdminRequests.length === 0 ? (
                  <Box sx={{ px: 2, py: 3, textAlign: 'center' }}>
                    <Typography variant="body2" color="text.secondary">
                      No pending user action requests.
                    </Typography>
                  </Box>
                ) : (
                  pendingAdminRequests.slice(0, 5).map((req) => (
                    <MenuItem
                      key={req.id}
                      onClick={() => {
                        setAdminAlertsAnchor(null);
                        navigate('/admin?tab=requests');
                      }}
                      sx={{ whiteSpace: 'normal', py: 1.25, alignItems: 'flex-start', flexDirection: 'column', gap: 0.25 }}
                    >
                      <Typography variant="caption" color="primary.main" fontWeight={800}>
                        {req.actionType} · {req.id}
                      </Typography>
                      <Typography variant="body2" fontWeight={600} noWrap sx={{ maxWidth: '100%' }}>
                        {req.subject}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        From: {req.requesterEmail}
                      </Typography>
                    </MenuItem>
                  ))
                )}
                <Divider />
                <Box sx={{ p: 1.25 }}>
                  <Button
                    fullWidth
                    size="small"
                    variant="contained"
                    onClick={() => {
                      setAdminAlertsAnchor(null);
                      navigate('/admin?tab=requests');
                    }}
                  >
                    Open Notifications &amp; Execute Actions
                  </Button>
                </Box>
              </Menu>
            </>
          )}

          {/* Notification bell */}
          {!isBlocked && (
            <Tooltip title="Fraud Alerts">
              <IconButton
                sx={{ mr: 1, color: 'text.secondary', '&:hover': { color: 'text.primary' } }}
                onClick={() => navigate('/fraud-alerts')}
                aria-label="fraud alerts"
              >
                <Badge badgeContent={unreadAlerts} color="error" max={9}>
                  <NotificationsIcon />
                </Badge>
              </IconButton>
            </Tooltip>
          )}

          {/* Avatar dropdown */}
          <IconButton onClick={handleMenuOpen} size="small" sx={{ ml: 0.5 }}>
            <Avatar
              sx={{
                width: 38,
                height: 38,
                background: 'linear-gradient(135deg, #6366f1 0%, #3b82f6 100%)',
                color: '#ffffff',
                fontSize: '0.875rem',
                fontWeight: 700,
                border: '2px solid',
                borderColor: isDark ? 'rgba(255,255,255,0.1)' : '#ffffff',
              }}
            >
              {initials}
            </Avatar>
          </IconButton>

          <Menu
            anchorEl={anchorEl}
            open={Boolean(anchorEl)}
            onClose={handleMenuClose}
            transformOrigin={{ horizontal: 'right', vertical: 'top' }}
            anchorOrigin={{ horizontal: 'right', vertical: 'bottom' }}
            PaperProps={{
              elevation: 4,
              sx: {
                mt: 1.5,
                minWidth: 230,
                borderRadius: 2.5,
                border: isDark ? '1px solid rgba(255,255,255,0.08)' : '1px solid #e2e8f0',
              },
            }}
          >
            <Box sx={{ px: 2, py: 1.5 }}>
              <Typography variant="subtitle2" fontWeight={700} color="text.primary">{user?.name}</Typography>
              <Typography variant="caption" color="text.secondary" display="block">{user?.email}</Typography>
              {isAdmin && (
                <Chip label="Administrator" size="small" color="primary" sx={{ mt: 0.75, height: 20, fontSize: '0.6875rem', fontWeight: 700 }} />
              )}
            </Box>
            <Divider />
            {!isBlocked && (
              <MenuItem onClick={handleProfile}>
                <ListItemIcon><PersonIcon fontSize="small" /></ListItemIcon>
                Profile
              </MenuItem>
            )}
            {isAdmin && (
              <MenuItem onClick={handleAdmin}>
                <ListItemIcon><AdminPanelIcon fontSize="small" color="primary" /></ListItemIcon>
                Admin Portal
              </MenuItem>
            )}
            <Divider />
            <MenuItem onClick={handleLogout} sx={{ color: 'error.main' }}>
              <ListItemIcon><LogoutIcon fontSize="small" color="error" /></ListItemIcon>
              Sign Out
            </MenuItem>
          </Menu>
        </Toolbar>

        {/* Account Blocked Persistent Banner */}
        {isBlocked && (
          <Alert severity="error" sx={{ borderRadius: 0, py: 0.5 }}>
            <strong>Account Restricted by Administrator:</strong>{' '}
            {blockStatus?.reason || 'Suspicious activity detected.'} — All website operations are suspended. You can only contact an admin below.
          </Alert>
        )}

        {/* Global Error Banner */}
        {globalError && (
          <Alert
            severity="error"
            action={
              <IconButton size="small" color="inherit" onClick={clearGlobalError}>
                <CloseIcon fontSize="small" />
              </IconButton>
            }
            sx={{ borderRadius: 0, py: 0.5 }}
          >
            {globalError}
          </Alert>
        )}
      </AppBar>
    </>
  );
}

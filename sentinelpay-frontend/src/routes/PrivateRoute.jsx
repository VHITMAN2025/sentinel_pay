import React from 'react';
import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { Box, CircularProgress } from '@mui/material';
import { useAuth } from '../context/AuthContext';

/**
 * PrivateRoute — wraps all authenticated-only pages.
 * Redirects unauthenticated users to /login.
 * Restricts admin-blocked users strictly to /support (Contact Admin).
 * Shows a centered spinner while the auth state is hydrating from localStorage.
 */
export default function PrivateRoute() {
  const { isAuthenticated, isBlocked, loading } = useAuth();
  const location = useLocation();

  if (loading) {
    return (
      <Box
        sx={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          minHeight: '100vh',
          bgcolor: 'background.default',
        }}
      >
        <CircularProgress size={48} thickness={4} />
      </Box>
    );
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  if (isBlocked && location.pathname !== '/support') {
    return <Navigate to="/support" replace />;
  }

  return <Outlet />;
}

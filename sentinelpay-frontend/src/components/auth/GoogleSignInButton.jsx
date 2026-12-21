/**
 * GoogleSignInButton.jsx — Renders Google Identity Services "Continue with Google"
 * when GOOGLE_CLIENT_ID is configured on auth-service, or an informative fallback button.
 */

import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Box, Button, CircularProgress } from '@mui/material';
import toast from 'react-hot-toast';
import { getGoogleConfig } from '../../api/authApi';
import { useAuth } from '../../context/AuthContext';

const GSI_SCRIPT_ID = 'google-identity-services-script';
const GSI_SCRIPT_SRC = 'https://accounts.google.com/gsi/client';

function GoogleGlyph() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true">
      <path fill="#4285F4" d="M23.745 12.27c0-.7-.06-1.4-.19-2.07H12v4.51h6.6c-.29 1.52-1.14 2.82-2.4 3.68v3.05h3.88c2.27-2.09 3.665-5.17 3.665-9.17Z" />
      <path fill="#34A853" d="M12 24c3.24 0 5.95-1.08 7.93-2.91l-3.88-3.05c-1.08.72-2.45 1.16-4.05 1.16-3.12 0-5.77-2.11-6.72-4.96H1.29v3.14C3.26 21.3 7.31 24 12 24Z" />
      <path fill="#FBBC05" d="M5.28 14.24c-.24-.72-.38-1.49-.38-2.24s.14-1.52.38-2.24V6.62H1.29C.47 8.24 0 10.06 0 12s.47 3.76 1.29 5.38l3.99-3.14Z" />
      <path fill="#EA4335" d="M12 4.75c1.77 0 3.35.61 4.6 1.8l3.42-3.42C17.95 1.19 15.24 0 12 0 7.31 0 3.26 2.7 1.29 6.62l3.99 3.14c.95-2.85 3.6-4.96 6.72-4.96Z" />
    </svg>
  );
}

export default function GoogleSignInButton({ mode = 'signin', onError }) {
  const { loginWithGoogle } = useAuth();
  const navigate = useNavigate();
  const buttonContainerRef = useRef(null);
  const [config, setConfig] = useState({ loaded: false, enabled: false, clientId: '' });
  const [gsiReady, setGsiReady] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    let cancelled = false;
    getGoogleConfig()
      .then((res) => {
        if (!cancelled) {
          setConfig({
            loaded: true,
            enabled: Boolean(res?.enabled && res?.clientId),
            clientId: res?.clientId || '',
          });
        }
      })
      .catch(() => {
        if (!cancelled) setConfig({ loaded: true, enabled: false, clientId: '' });
      });
    return () => { cancelled = true; };
  }, []);

  useEffect(() => {
    if (!config.enabled || !config.clientId) return;

    let cancelled = false;
    const initGsi = () => {
      if (cancelled || !window.google?.accounts?.id || !buttonContainerRef.current) return;
      try {
        window.google.accounts.id.initialize({
          client_id: config.clientId,
          callback: async (response) => {
            if (!response?.credential) return;
            setSubmitting(true);
            if (onError) onError('');
            try {
              const user = await loginWithGoogle(response.credential);
              toast.success(`Signed in as ${user?.name || user?.email}`);
              navigate('/dashboard', { replace: true });
            } catch (err) {
              const msg = err?.message || 'Google sign-in failed';
              if (onError) onError(msg);
              toast.error(msg);
            } finally {
              setSubmitting(false);
            }
          },
        });
        buttonContainerRef.current.innerHTML = '';
        window.google.accounts.id.renderButton(buttonContainerRef.current, {
          theme: 'outline',
          size: 'large',
          text: mode === 'signup' ? 'signup_with' : 'continue_with',
          shape: 'rectangular',
          width: 360,
        });
        setGsiReady(true);
      } catch {
        setGsiReady(false);
      }
    };

    if (window.google?.accounts?.id) {
      initGsi();
      return () => { cancelled = true; };
    }

    let script = document.getElementById(GSI_SCRIPT_ID);
    if (!script) {
      script = document.createElement('script');
      script.id = GSI_SCRIPT_ID;
      script.src = GSI_SCRIPT_SRC;
      script.async = true;
      script.defer = true;
      document.head.appendChild(script);
    }
    script.addEventListener('load', initGsi);
    return () => {
      cancelled = true;
      script?.removeEventListener('load', initGsi);
    };
  }, [config.enabled, config.clientId, mode, loginWithGoogle, navigate, onError]);

  const handleFallbackClick = () => {
    if (config.enabled && window.google?.accounts?.id) {
      window.google.accounts.id.prompt();
      return;
    }
    const msg = 'Google Sign-In requires GOOGLE_CLIENT_ID to be set in your .env file.';
    if (onError) onError(msg);
    toast(msg, { icon: '🔐' });
  };

  return (
    <Box sx={{ width: '100%' }}>
      {config.enabled && (
        <Box
          ref={buttonContainerRef}
          sx={{
            display: gsiReady && !submitting ? 'flex' : 'none',
            justifyContent: 'center',
            minHeight: 44,
          }}
        />
      )}

      {(!gsiReady || submitting) && (
        <Button
          type="button"
          variant="outlined"
          fullWidth
          size="large"
          disabled={submitting}
          onClick={handleFallbackClick}
          startIcon={submitting ? <CircularProgress size={18} /> : <GoogleGlyph />}
          sx={{
            py: 1.25,
            borderColor: 'divider',
            color: 'text.primary',
            fontWeight: 600,
            textTransform: 'none',
            '&:hover': {
              borderColor: 'primary.main',
              bgcolor: 'action.hover',
            },
          }}
        >
          {submitting ? 'Signing in with Google...' : 'Continue with Google'}
        </Button>
      )}
    </Box>
  );
}

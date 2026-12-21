import apiClient from './axiosConfig';

/**
 * authApi — wraps POST /auth/register and POST /auth/login
 *
 * Both endpoints are public (no JWT required).
 * Both return AuthResponse: { token, email, name, upiId, message }
 */

/**
 * Register a new user.
 * @param {{ name: string, email: string, password: string }} payload
 * @returns {Promise<{ token, email, name, upiId, message }>}
 */
export const register = async (payload) => {
  const { data } = await apiClient.post('/auth/register', payload);
  return data;
};

/**
 * Log in and receive a JWT token.
 * @param {{ email: string, password: string }} payload
 * @returns {Promise<{ token, email, name, upiId, message }>}
 */
export const login = async (payload) => {
  const { data } = await apiClient.post('/auth/login', payload);
  return data;
};

/**
 * Fetch Google OAuth configuration from auth-service.
 * @returns {Promise<{ enabled: boolean, clientId: string }>}
 */
export const getGoogleConfig = async () => {
  const { data } = await apiClient.get('/auth/google-config');
  return data;
};

/**
 * Authenticate or auto-register with a verified Google ID token.
 * @param {string} idToken
 * @returns {Promise<{ token, refreshToken, email, name, upiId, role, message }>}
 */
export const googleLogin = async (idToken) => {
  const { data } = await apiClient.post('/auth/google', { idToken });
  return data;
};

/**
 * Check auth-service liveness.
 */
export const healthCheck = async () => {
  const { data } = await apiClient.get('/auth/health');
  return data;
};

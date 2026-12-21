/**
 * requestApi.js — User-to-Admin support & action request endpoints
 */
import apiClient from './axiosConfig';

export async function submitAdminRequest(payload) {
  const { data } = await apiClient.post('/api/fraud/requests', payload);
  return data;
}

export async function getMyAdminRequests() {
  const { data } = await apiClient.get('/api/fraud/requests/my');
  return data;
}

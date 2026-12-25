import React, { useEffect, useRef, useState, useCallback } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Divider,
  IconButton,
  Stack,
  TextField,
  Tooltip,
  Typography,
} from '@mui/material';
import QrCodeScannerIcon from '@mui/icons-material/QrCodeScanner';
import ShieldIcon from '@mui/icons-material/Shield';
import GppBadIcon from '@mui/icons-material/GppBad';
import GppMaybeIcon from '@mui/icons-material/GppMaybe';
import VerifiedUserIcon from '@mui/icons-material/VerifiedUser';
import UploadFileIcon from '@mui/icons-material/UploadFile';
import VideocamIcon from '@mui/icons-material/Videocam';
import VideocamOffIcon from '@mui/icons-material/VideocamOff';
import ClearIcon from '@mui/icons-material/Clear';
import ArrowForwardIcon from '@mui/icons-material/ArrowForward';
import jsQR from 'jsqr';
import { inspectPaymentLink } from '../../api/fraudApi';

const SAMPLE_PAYLOADS = [
  {
    label: 'Safe Shop QR',
    color: 'success',
    payload: 'upi://pay?pa=sharma.groceries@okhdfcbank&pn=Sharma%20Groceries&am=250&cu=INR&tn=Groceries',
  },
  {
    label: 'Typosquatted QR',
    color: 'error',
    payload: 'upi://pay?pa=paytmcare@upi&pn=Paytm%20Support&am=4999&tn=KYC%20Update',
  },
  {
    label: 'Leetspeak Phish',
    color: 'error',
    payload: 'upi://pay?pa=g00glepay.refund@ybl&pn=GooglePay%20Refund&am=1999',
  },
  {
    label: 'Malware .APK Link',
    color: 'error',
    payload: 'https://pay-verify-bonus.xyz/upi-reward.apk',
  },
  {
    label: 'XSS Script URI',
    color: 'error',
    payload: ['javascript', 'alert(document.cookie)'].join(':'),
  },
];

const THREAT_META = {
  SAFE: { severity: 'success', label: 'SAFE', icon: <VerifiedUserIcon fontSize="small" /> },
  WARNING: { severity: 'warning', label: 'WARNING', icon: <GppMaybeIcon fontSize="small" /> },
  BLOCKED: { severity: 'error', label: 'BLOCKED', icon: <GppBadIcon fontSize="small" /> },
};

/**
 * Real-Time QR & Link Malware/Phishing Inspector.
 * Scans typed/pasted QR strings, payment URLs, uploaded QR images, or webcam QR frames
 * and calls /api/fraud/inspect-link in real time before allowing UPI form auto-fill.
 */
export default function QrSecurityScanner({ onApplySafeQr }) {
  const [payload, setPayload] = useState('');
  const [scanning, setScanning] = useState(false);
  const [report, setReport] = useState(null);
  const [scanError, setScanError] = useState('');
  const [cameraActive, setCameraActive] = useState(false);
  const [cameraNote, setCameraNote] = useState('');

  const abortRef = useRef(null);
  const fileInputRef = useRef(null);
  const videoRef = useRef(null);
  const streamRef = useRef(null);
  const scanTimerRef = useRef(null);

  const stopCamera = useCallback(() => {
    if (scanTimerRef.current) {
      clearInterval(scanTimerRef.current);
      scanTimerRef.current = null;
    }
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((track) => track.stop());
      streamRef.current = null;
    }
    setCameraActive(false);
  }, []);

  useEffect(() => () => {
    abortRef.current?.abort();
    stopCamera();
  }, [stopCamera]);

  // Debounced real-time inspection on input change
  useEffect(() => {
    const trimmed = payload.trim();
    if (!trimmed) {
      abortRef.current?.abort();
      setReport(null);
      setScanError('');
      setScanning(false);
      return undefined;
    }

    const handle = setTimeout(async () => {
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;

      setScanning(true);
      setScanError('');
      try {
        const result = await inspectPaymentLink(trimmed, controller.signal);
        setReport(result);
      } catch (err) {
        if (err?.name !== 'CanceledError' && err?.code !== 'ERR_CANCELED') {
          setScanError(err?.response?.data?.message || err?.message || 'Unable to inspect payload right now.');
        }
      } finally {
        if (!controller.signal.aborted) {
          setScanning(false);
        }
      }
    }, 250);

    return () => clearTimeout(handle);
  }, [payload]);

  const readFileAsDataUrl = (file) =>
    new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = () => reject(new Error('Failed to read image file'));
      reader.readAsDataURL(file);
    });

  const decodeQrFromImageDataUrl = (dataUrl) =>
    new Promise((resolve, reject) => {
      const img = new Image();
      img.onload = () => {
        try {
          const maxDim = 1024;
          const scale = Math.min(1, maxDim / Math.max(img.width || 1, img.height || 1));
          const w = Math.max(1, Math.round(img.width * scale));
          const h = Math.max(1, Math.round(img.height * scale));
          // Add white quiet-zone padding so tightly cropped QR screenshots decode reliably
          const pad = 24;
          const canvas = document.createElement('canvas');
          canvas.width = w + pad * 2;
          canvas.height = h + pad * 2;
          const ctx = canvas.getContext('2d', { willReadFrequently: true });
          if (!ctx) {
            resolve(null);
            return;
          }
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, canvas.width, canvas.height);
          ctx.drawImage(img, pad, pad, w, h);
          const imageData = ctx.getImageData(0, 0, canvas.width, canvas.height);
          const code = jsQR(imageData.data, imageData.width, imageData.height, {
            inversionAttempts: 'attemptBoth',
          });
          resolve(code?.data || null);
        } catch (err) {
          reject(err);
        }
      };
      img.onerror = () => reject(new Error('Unsupported or corrupted image file'));
      img.src = dataUrl;
    });

  const handleQrImageUpload = async (event) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;

    setCameraNote('');
    try {
      const dataUrl = await readFileAsDataUrl(file);
      let decoded = await decodeQrFromImageDataUrl(dataUrl);

      if (!decoded && typeof window !== 'undefined' && 'BarcodeDetector' in window && typeof createImageBitmap === 'function') {
        const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
        const bitmap = await createImageBitmap(file);
        const codes = await detector.detect(bitmap);
        bitmap.close?.();
        decoded = codes?.[0]?.rawValue || null;
      }

      if (decoded) {
        setPayload(decoded);
      } else {
        setCameraNote('No QR code detected inside the uploaded image. Try a clearer crop or paste the link/UPI directly.');
      }
    } catch {
      setCameraNote('Could not decode QR image. Try pasting the QR payload manually.');
    }
  };

  const startCameraScan = async () => {
    setCameraNote('');
    if (typeof window === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
      setCameraNote('Live webcam access requires HTTPS/localhost and camera permission; use Paste or Upload QR instead.');
      return;
    }

    try {
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } });
      streamRef.current = stream;
      setCameraActive(true);
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
        await videoRef.current.play();
      }
      const offscreenCanvas = document.createElement('canvas');
      const nativeDetector = 'BarcodeDetector' in window
        ? new window.BarcodeDetector({ formats: ['qr_code'] })
        : null;

      scanTimerRef.current = setInterval(async () => {
        const video = videoRef.current;
        if (!video || video.readyState < 2 || !video.videoWidth || !video.videoHeight) return;
        try {
          offscreenCanvas.width = video.videoWidth;
          offscreenCanvas.height = video.videoHeight;
          const ctx = offscreenCanvas.getContext('2d', { willReadFrequently: true });
          if (ctx) {
            ctx.drawImage(video, 0, 0, offscreenCanvas.width, offscreenCanvas.height);
            const frame = ctx.getImageData(0, 0, offscreenCanvas.width, offscreenCanvas.height);
            const decoded = jsQR(frame.data, frame.width, frame.height, {
              inversionAttempts: 'dontInvert',
            });
            if (decoded?.data) {
              setPayload(decoded.data);
              stopCamera();
              return;
            }
          }
          if (nativeDetector) {
            const codes = await nativeDetector.detect(video);
            if (codes?.length && codes[0]?.rawValue) {
              setPayload(codes[0].rawValue);
              stopCamera();
            }
          }
        } catch {
          // Ignore single-frame decode errors
        }
      }, 300);
    } catch {
      stopCamera();
      setCameraNote('Camera permission denied or no camera found.');
    }
  };

  const threat = THREAT_META[report?.threatLevel] || THREAT_META.WARNING;
  const canApplySafe = Boolean(report?.safeToProceed && report?.payeeUpiId && typeof onApplySafeQr === 'function');

  return (
    <Card sx={{ mb: 3 }}>
      <CardContent sx={{ p: 3 }}>
        <Box sx={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: 1.5, mb: 1.5 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            <QrCodeScannerIcon color="primary" />
            <Typography variant="h6" fontWeight={700}>
              Real-Time QR &amp; Link Malware Inspector
            </Typography>
            <Chip
              size="small"
              icon={<ShieldIcon />}
              label="Live Guard"
              color="primary"
              variant="outlined"
            />
          </Box>

          <Stack direction="row" spacing={1}>
            <input
              ref={fileInputRef}
              type="file"
              accept="image/*"
              hidden
              onChange={handleQrImageUpload}
            />
            <Button
              size="small"
              variant="outlined"
              startIcon={<UploadFileIcon />}
              onClick={() => fileInputRef.current?.click()}
            >
              Upload QR
            </Button>
            <Button
              size="small"
              variant={cameraActive ? 'contained' : 'outlined'}
              color={cameraActive ? 'error' : 'primary'}
              startIcon={cameraActive ? <VideocamOffIcon /> : <VideocamIcon />}
              onClick={cameraActive ? stopCamera : startCameraScan}
            >
              {cameraActive ? 'Stop Camera' : 'Camera Scan'}
            </Button>
          </Stack>
        </Box>

        <Typography variant="body2" color="text.secondary" mb={2}>
          Paste or scan any UPI QR URI, payment link, or merchant handle. SentinelPay checks in real time for malware downloads (.apk/.exe), XSS URIs, URL shorteners, leetspeak/typosquatted brands, and live Redis blocklists before allowing payment auto-fill.
        </Typography>

        <TextField
          fullWidth
          size="small"
          label="QR Payload / Payment Link / UPI ID"
          placeholder="upi://pay?pa=sharma.groceries@okhdfcbank&pn=Sharma%20Groceries&am=250  or  https://..."
          value={payload}
          onChange={(e) => setPayload(e.target.value)}
          InputProps={{
            endAdornment: (
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                {scanning && <CircularProgress size={16} />}
                {payload && (
                  <Tooltip title="Clear scanner">
                    <IconButton size="small" aria-label="clear scanner" onClick={() => setPayload('')}>
                      <ClearIcon fontSize="small" />
                    </IconButton>
                  </Tooltip>
                )}
              </Box>
            ),
          }}
          sx={{ mb: 1.5 }}
        />

        {/* 1-click Demo / Attack Samples */}
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1, mb: cameraActive || cameraNote || scanError || report ? 2 : 0 }}>
          <Typography variant="caption" color="text.secondary" sx={{ alignSelf: 'center', mr: 0.5 }}>
            Test samples:
          </Typography>
          {SAMPLE_PAYLOADS.map((sample) => (
            <Chip
              key={sample.label}
              size="small"
              label={sample.label}
              color={sample.color}
              variant="outlined"
              clickable
              onClick={() => setPayload(sample.payload)}
            />
          ))}
        </Box>

        {cameraActive && (
          <Box sx={{ mb: 2, borderRadius: 2, overflow: 'hidden', border: '1px solid', borderColor: 'divider', maxWidth: 360 }}>
            <video ref={videoRef} muted playsInline style={{ width: '100%', display: 'block' }} />
          </Box>
        )}

        {cameraNote && (
          <Alert severity="info" sx={{ mb: 2, borderRadius: 2 }}>
            {cameraNote}
          </Alert>
        )}

        {scanError && (
          <Alert severity="error" sx={{ mb: 2, borderRadius: 2 }}>
            {scanError}
          </Alert>
        )}

        {report && (
          <Alert
            severity={threat.severity}
            icon={threat.icon}
            sx={{ borderRadius: 2 }}
          >
            <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: 1, mb: 0.75 }}>
              <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                <Typography variant="subtitle2" fontWeight={700}>
                  Security Verdict: {threat.label}
                </Typography>
                {report.category && (
                  <Chip size="small" label={report.category} color={threat.severity} variant="outlined" />
                )}
                {report.inputType && (
                  <Chip size="small" label={report.inputType} variant="outlined" />
                )}
              </Stack>

              <Button
                size="small"
                variant="contained"
                color="success"
                endIcon={<ArrowForwardIcon />}
                disabled={!canApplySafe}
                onClick={() => onApplySafeQr({
                  payeeUpiId: report.payeeUpiId,
                  amount: report.amount,
                  payeeName: report.payeeName,
                })}
              >
                {canApplySafe ? 'Fill Safe UPI Form' : 'Auto-Fill Locked'}
              </Button>
            </Box>

            {(report.payeeUpiId || report.payeeName || report.amount || report.note) && (
              <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, my: 0.75 }}>
                {report.payeeUpiId && (
                  <Typography variant="caption">
                    <strong>Payee UPI:</strong> {report.payeeUpiId}
                  </Typography>
                )}
                {report.payeeName && (
                  <Typography variant="caption">
                    <strong>Name:</strong> {report.payeeName}
                  </Typography>
                )}
                {report.amount != null && (
                  <Typography variant="caption">
                    <strong>Amount:</strong> ₹{report.amount}
                  </Typography>
                )}
                {report.note && (
                  <Typography variant="caption">
                    <strong>Note:</strong> {report.note}
                  </Typography>
                )}
              </Box>
            )}

            <Divider sx={{ my: 0.75 }} />

            {Array.isArray(report.findings) && report.findings.map((finding, idx) => (
              <Typography key={idx} variant="caption" display="block">
                • {finding}
              </Typography>
            ))}

            {report.recommendation && (
              <Typography variant="caption" fontWeight={700} display="block" sx={{ mt: 0.75 }}>
                {report.recommendation}
              </Typography>
            )}
          </Alert>
        )}
      </CardContent>
    </Card>
  );
}

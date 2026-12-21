# CPU vision deployment

The API reads VISION_PROVIDER and ML_WEIGHTS_DIR through app.core.config.
Set VISION_PROVIDER=real and supply the directory with both ONNX exports.
Keep the artifacts outside the public uploads directory. SHA-256 checks in
app/services/onnx_vision.py pin the deployed exports. A missing or changed
artifact must fail verification and mark health degraded.

* yolo11n-4.onnx comes from the SafeResale improved-yolo11n-4 best.pt
  checkpoint, exported with Ultralytics, input 640, opset 17, simplify=False.
  It predicts eight defect classes. Condition grading uses the worst
  confidence-weighted severity, matching the project provider.
* auth-linear.onnx comes from dima806/ai_vs_human_generated_image_detection
  using ViTForImageClassification, eager attention, 224 RGB, opset 17,
  input pixel_values and ONNX Runtime dynamic QInt8 MatMul/Gemm quantization.
  The result is an estimate. It cannot prove photo provenance.
* OpenCV runs the existing image quality checks. NVIDIA product identification
  is optional and separate. An unavailable service must not imply a successful
  product identification.

Install requirements.txt. Set TEST_VISION_DIR to the private artifact directory
when running pytest to exercise actual inference. Check /health for the loaded
versions, then check a new listing for non-simulated condition and authenticity
results. Old reports retain their original provenance until re-verification.

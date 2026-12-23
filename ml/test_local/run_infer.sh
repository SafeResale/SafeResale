#!/bin/bash
# Run the actual infer.py script from the repo inside Docker
cd /ml/m2_condition_classification
python scripts/infer.py \
  --model /work/runs/improved-effv2s/model.keras \
  --source /work/test_images \
  --cpu

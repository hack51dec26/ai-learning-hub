#!/usr/bin/env bash
# Descarrega o modelo local do assistente (uma vez) para o volume do Ollama. Depois disso corre sem internet.
# Uso: scripts/ollama-pull.sh [modelo]      (por defeito o mesmo de KLX_AI_MODEL)
set -euo pipefail
MODEL="${1:-${KLX_AI_MODEL:-qwen2.5:7b-instruct}}"
docker compose --profile ai up -d ollama
docker exec ai-learning-hub-ollama ollama pull "$MODEL"
docker exec ai-learning-hub-ollama ollama list

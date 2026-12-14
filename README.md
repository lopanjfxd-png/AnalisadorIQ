# Analisador IQ

Aplicativo Android independente para análise técnica e comparação dos timeframes M1, M5, M10 e M15.

## Objetivo
Exibir indicadores e alertas informativos de CALL, PUT ou AGUARDAR. A decisão de operar permanece sempre com o usuário. O aplicativo não executa operações na IQ Option.

## Estrutura
- `android/`: aplicativo Android nativo em Kotlin e Jetpack Compose.
- `backend/`: API de análise em Python/FastAPI e proxy de dados OTCharts.
- `.github/workflows/`: compilação automática do APK.

## OTCharts
O backend consulta a API OTCharts no book `iq`, usando `/v1/symbols`, `/v1/candles` e `/v1/usage`. A chave deve ser definida somente no ambiente do servidor pela variável `OTCHARTS_API_KEY`. Nunca inserir a chave no app Android ou no GitHub.

Timeframes aceitos: M1=60, M5=300, M10=600 e M15=900 segundos. O plano gratuito não oferece streaming e tem limite de requisições no primeiro mês; por isso, o app não deve fazer polling automático contínuo.

## Executar o backend localmente
```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export OTCHARTS_API_KEY="sua-chave"
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

## Estado
O APK inicial compila, mas ainda é uma interface-base. O backend proxy foi adicionado, mas precisa de implantação em servidor e teste com uma chave válida antes de ser considerado conectado. A interface Android ainda precisa ser ligada ao backend.

## Segurança e validação
Nunca coloque chaves de API no código, no repositório ou em capturas de tela. Sinais e estatísticas não são garantias de resultado. Antes de exibir métricas de desempenho, implementar backtest sem vazamento de dados e validação fora da amostra.

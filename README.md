# Analisador IQ

Aplicativo Android para análise técnica informativa e comparação dos timeframes M1, M5, M10 e M15. Não executa operações na IQ Option; a decisão permanece com o usuário.

## Arquitetura
- `android/`: aplicativo Android nativo em Kotlin e Jetpack Compose.
- `backend/`: API FastAPI que protege a chave OTCharts e fornece catálogo/candles ao app.
- `render.yaml`: implantação do backend no Render.
- `.github/workflows/`: testes Python e compilação do APK.

## Fonte de dados
A integração usa OTCharts, fonte independente e somente leitura para dados IQ Option. Não é uma API oficial da IQ Option, não exige login/SSID da corretora e não envia ordens. A chave OTCharts fica exclusivamente no ambiente do servidor como `OTCHARTS_API_KEY`.

O catálogo é dinâmico em `/v1/market/symbols`; candles são consultados em `/v1/market/candles` com `tf` em segundos: M1=60, M5=300, M10=600 e M15=900. O backend calcula EMA 12/26, RSI 14, MACD e ATR 14. A interface Android permite selecionar o ativo e o período, consultar os dados e visualizar os indicadores.

## Implantação atual
Backend publicado no Render:
- URL: https://analisador-iq-api.onrender.com
- Health: https://analisador-iq-api.onrender.com/health
- Serviço: `analisador-iq-api`

Variáveis secretas no Render:
- `OTCHARTS_API_KEY`: chave OTCharts, somente no servidor.
- `APP_API_TOKEN`: token de acesso do aplicativo, gerado pelo Render.
- `PYTHON_VERSION`: versão Python definida no Blueprint.

O app solicita o `APP_API_TOKEN) ao usuário e armazena-o com EncryptedSharedPreferences. Não inserir nenhuma chave em código-fonte, GitHub ou APK. O token de aplicação é uma proteção básica para o MVP, não equivale a autenticação forte por usuário/dispositivo; antes de distribuição ampla, implementar identidade por dispositivo/usuário, limites de uso, cache e proteção contra abuso.

## Configuração no Android
1. No Render, abra o serviço `analisador-iq-api) e a seção Environment.
2. Revele/copie somente o valor de `APP_API_TOKEN) no próprio aparelho; nunca envie esse valor em mensagens ou capturas.
3. Abra o app e cole o token no campo "Token de acesso do servidor".
4. Toque em "Salvar token", depois "Carregar" para buscar o catálogo e selecione um ativo.
5. Escolha M1/M5/M10/M15 e toque em "Analisar ativo".

A chave `OTCHARTS_API_KEY) nunca deve ser colocada no aplicativo.

## Cota e uso responsável
A documentação atual da OTCharts informa que o nível gratuito tem 200 requisições no primeiro mês e não oferece streaming; confirme a cota e o plano na sua conta antes de fazer consultas repetidas. Cada consulta REST consome cota. Evite atualizar candles em loop. O endpoint `/v1/market/usage` permite consultar o uso sem fazer uma consulta de candles.

## Testes e build
Backend:
```bash
cd backend
pip install -r requirements.txt -r requirements-dev.txt
PYTHONPATH=. pytest -q
```

Android: o workflow `Android Debug APK` compila com JDK 17 e Gradle 8.9 quando há alterações em `android/**). Baixe o artefato `AnalisadorIQ-debug` na execução concluída do GitHub Actions.

## Limitações conhecidas
- A consulta inicial ao catálogo e candles precisa ser validada com a chave e as permissões reais da conta OTCharts.
- O serviço Render gratuito pode suspender após inatividade; a primeira chamada pode demorar.
- Os indicadores exibidos ainda não formam um sinal CALL/PUT validado.
- Não divulgar taxa de acerto ou probabilidade sem backtest sem look-ahead bias, validação walk-forward e paper trading.
- OTC são cotações próprias do broker, não cotações do mercado interbancário.

## Segurança
Nunca compartilhar `OTCHARTS_API_KEY) ou `APP_API_TOKEN). Não inserir segredos em logs, prints, código, repositório ou APK. Não usar senha, cookies ou SSID da IQ Option.

# Analisador IQ

Aplicativo Android independente para análise técnica e comparação dos timeframes M1, M5, M10 e M15.

## Objetivo
Exibir indicadores e alertas informativos de CALL, PUT ou AGUARDAR. A decisão de operar permanece sempre com o usuário. O aplicativo não executa operações na IQ Option.

## Estrutura
- `android/`: aplicativo Android nativo em Kotlin e Jetpack Compose.
- `backend/`: API de análise em Python/FastAPI e proxy de dados OTCharts.
- `.github/workflows/`: compilação Android e testes automatizados do backend.

## Fonte de dados OTCharts
A integração usa o book `iq` da OTCharts, uma fonte independente e somente leitura; não é uma API oficial publicada pela IQ Option. Não exige login, senha ou sessão da corretora. A chave OTCharts deve existir somente como variável secreta no servidor: `OTCHARTS_API_KEY`.

O catálogo de instrumentos é obtido dinamicamente em `/v1/symbols?venue=iq`; não mantemos uma lista de símbolos presumida. Os candles usam `/v1/candles` com `venue=iq`, `symbol`, `tf` em segundos e `limit`. Os timeframes planejados são M1=60, M5=300, M10=600 e M15=900 segundos, sujeitos à confirmação de disponibilidade no book.

**Cota:** a documentação principal da OTCharts informa que a chave gratuita tem 200 requisições no primeiro mês e não oferece streaming. Há páginas públicas auxiliares com números diferentes; por segurança, adotamos o limite mais restritivo até confirmação no painel da conta. Não fazer polling contínuo nem consultas repetidas. O endpoint de uso deve ser consultado antes de qualquer teste de candles.

## Executar o backend localmente
```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt -r requirements-dev.txt
export OTCHARTS_API_KEY="sua-chave"
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

## Testes
```bash
cd backend
pip install -r requirements.txt -r requirements-dev.txt
PYTHONPATH=. pytest -q
```
O workflow `Backend Tests` executa esses testes automaticamente em alterações no backend.

## Estado real do projeto
- O APK anterior é somente uma interface-base; ainda não está integrado à fonte de mercado.
- O backend contém proxy para catálogo e candles, além de EMA, RSI, MACD e ATR.
- O backend ainda não foi implantado em servidor nem testado com uma chave OTCharts real.
- O app Android ainda precisa consumir a API e apresentar os dados de forma integrada.
- Ainda não há estratégia CALL/PUT validada. Nenhuma taxa de acerto deve ser anunciada antes de backtest sem look-ahead bias, validação walk-forward e paper trading.

## Segurança
Nunca inserir chaves no app Android, no repositório, em logs ou capturas de tela. Antes de publicar um servidor acessível pela internet, implementar autenticação do aplicativo, limites de uso e proteção contra abuso; não publicar o proxy aberto. Não usar senha, cookies ou SSID da IQ Option.

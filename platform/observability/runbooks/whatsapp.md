# WhatsApp (WAHA)

**Alertas:** `WorkshopWhatsAppSessionDown`, `WorkshopWhatsAppNotificationsFailing` (avisos).
**Dono:** `platform`.

## Impacto

A API continua servindo; o que para são as notificações automáticas de pedido. Cada
envio vira um contato com `deliveryStatus = FAILED` e o front oferece o fallback
manual (`wa.me`). Um cliente não avisado pode atrasar a retirada do aparelho.

## Sinais

- `workshop_whatsapp_session_up == 0`: o probe de 60 s não vê a sessão WAHA como
  `WORKING`.
- `increase(workshop_whatsapp_notifications_failed_total[15m])`: envios recusados
  pelo provider, telefone inválido ou cliente sem telefone (`failure_class`).
  Contadores só existem depois do primeiro evento: série ausente não é falha.

## Diagnóstico

1. O container `workshop-waha` está `healthy`?
   `docker ps --filter name=workshop-waha` (PRD: só leitura).
2. Na API, o provider está ligado? `GET /v1/whatsapp-sessions/status` deve trazer
   `enabled=true`, `provider=waha` e o estado da sessão.
3. Estado `SCAN_QR_CODE`: o número foi desconectado e precisa ser pareado de novo
   em Configurações → Mensagens (admin, no app). Estado `STOPPED`/`FAILED`: o
   provider não está de pé ou a sessão foi encerrada.
4. No Grafana (`workshop_whatsapp_notifications_failed_total`), separe por
   `failure_class`:
   - `delivery_rejected`: WAHA recusou o envio (sessão fora, número inválido ou
     bloqueio do WhatsApp). Veja `docker logs --tail 200 workshop-waha`.
   - `missing_phone`: cadastro sem telefone; corrija o cliente no app.
   - `unexpected`: erro fora do contrato do provider; veja os logs da API
     (`logger="workshop.events"` e o WARN de envio, sem telefone).
5. `provider=noop`: notificações automáticas desligadas por configuração
   (`WHATSAPP_NOTIFICATIONS_ENABLED=false` ou `WHATSAPP_PROVIDER=noop`); nesse
   ambiente o alerta não dispara porque o gauge não existe.

## Mitigação

- Sessão caída: reconectar pelo app (QR Code). Se o container caiu, suba o perfil
  WAHA do compose pela rotina de deploy; em PRD não altere o container à mão.
- Falhas concentradas em um cliente: corrija o telefone no cadastro; o próximo
  envio usa o telefone principal.
- Falhas em todos os envios com a sessão `WORKING`: reinicie o container WAHA pela
  rotina de deploy e confirme o pareamento.

## Recuperação

Resolve quando o probe volta a ver `WORKING` (gauge 1) ou quando os envios voltam a
passar por 10 minutos. O Telegram recebe a mensagem de resolução.

# StaticHost — Servidor Estático Doméstico (Android)

Aplicativo Android em Kotlin + Jetpack Compose para hospedar pastas locais como servidores HTTP estáticos na rede doméstica.

## O que o usuário faz
1. Escolhe a pasta (via Storage Access Framework, sem permissões invasivas).
2. Define a porta (**Automática** ou **Manual** entre 1024 e 65535).
3. Toca em **Ativar servidor** e copia o endereço exibido.

## Painel Técnico (local discreto e separado)
Acessível pelo ícone de ajustes no topo da tela, separado da tela principal:
- **Resumo**: status, IP local, porta ativa, conexões simultâneas, total de requisições, erros, tráfego e QR Code para abrir em outros dispositivos.
- **Logs**: histórico em tempo real das requisições (método, rota, status HTTP, IP do cliente, tamanho e latência).
- **Opções**: listagem automática de diretório (quando não há `index.html`), cabeçalhos CORS (`*`) e bloqueio de hibernação Wi-Fi.

## Como compilar
1. Abra a pasta `HomeStaticServer` no **Android Studio** (Ladybug ou superior, JDK 17).
2. Aguarde a sincronização do Gradle.
3. Execute em um dispositivo físico na mesma rede Wi-Fi ou gere o APK via `Build > Build Bundle(s) / APK(s) > Build APK(s)`.

# Logowanie (Paper 1.21.4, Java 21)

## Budowanie
Wymagane: JDK 21, Maven, internet (pobranie zależności).

    mvn clean package

Wynik: `target/Logowanie-1.0.0.jar`

## Instalacja
1. Do `plugins/` wrzuć `Logowanie-1.0.0.jar` oraz **PacketEvents (spigot) 2.14.0 lub nowszy**.
2. W `server.properties` ustaw `online-mode=false` i `enforce-secure-profile=false`.
3. Uruchom serwer i sprawdź konsolę.

## Test przed udostępnieniem graczom
1. Rejestracja i logowanie z launchera non-premium.
2. Na koncie premium: `/premium`, `/premium potwierdz`, wyjdź i wejdź (wejście bez /login).
3. Ten sam nick z launchera non-premium: brak wejścia.
4. Sprawdź, czy w `logs/latest.log` nie ma haseł.

## Komendy
`/register`, `/login`, `/premium`, `/cracked`, `/zmienhaslo <nick> <haslo>`,
`/logowanie reload`, `/logowanie cracked <nick>` (ratunek dla zablokowanego konta).

## Ograniczenia
- Serwer musi przyjmować połączenia bezpośrednio (bez Velocity/BungeeCord).
- Gracz premium zachowuje UUID offline (nie traci ekwipunku); skiny premium nie są ustawiane.
- Pirat, który podrobi prawdziwe UUID, nie wejdzie, ale jego klient może pokazać własny
  błąd sesji zamiast komunikatu pluginu.
- Otwarcia własnego ekwipunku (E) serwer nie widzi; blokowane są w nim wszystkie kliknięcia.

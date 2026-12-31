# Agrega funciones de tu auto

[English](CAR_SIGNALS.md) · **Español** · [简体中文](CAR_SIGNALS.zh-CN.md)

El launcher puede mostrar lo que el auto sabe: velocidad, RPM, direccionales, freno, palanca de cambios, puertas, aire
acondicionado. La velocidad y las RPM son estándar. Lo demás se guarda en un lugar distinto en cada modelo, así que hay que
encontrarlo una vez por auto. Esta guía es para hacerlo en el tuyo con un asistente de IA, sin saber de OBD.

## Primero, la seguridad

- Al auto solo se le envían solicitudes de **lectura**. La herramienta de sondeo rechaza todo lo demás (borrar códigos, mover actuadores, escribir).
- Mueve los controles solo con el auto **estacionado al aire libre, en terreno plano, con el freno de mano puesto y sin nadie cerca del auto**.
  Para R y D, alguien se sienta en el asiento del conductor con el pie en el freno.
- **Nadie mira ni toca una pantalla mientras se conduce.**
- Si aparece un testigo de advertencia nuevo o cualquier cosa rara, detente y desconecta el adaptador.
- Leer tiene un riesgo bajo, no nulo. Es tu auto y es tu decisión.

## Qué necesitas

| | |
|---|---|
| **Adaptador** | Un ELM327 con Bluetooth **LE** (4.0 o posterior) cuyo nombre contenga "OBD", con el servicio `fff0`. Los de Bluetooth clásico y los de Wi-Fi todavía no funcionan, y los adaptadores hechos para la app de una marca normalmente no son ELM327 |
| **Estéreo** | Android 8 o posterior, con la depuración USB o inalámbrica activada. Para buscar también sirve un teléfono Android cerca del auto |
| **Computadora** | El proyecto preparado como en [DEVELOPMENT.es.md](DEVELOPMENT.es.md#1-entorno) y un asistente de IA que ejecute comandos |
| **Tiempo** | Dos personas, cerca de una hora con el auto estacionado. Con el motor apagado la batería no se carga: 15 minutos como máximo cada vez |

Antes de comprar algo: si el estéreo ya muestra las puertas o el aire acondicionado, la señal puede venir de su propia app CAN y no necesitar adaptador.

## Empieza

Abre el repositorio en Claude Code y pega esto. Con otros asistentes, pídeles que lean primero `CLAUDE.md` y los dos archivos
`.claude/skills/map-car-signal/SKILL.md` y `.claude/skills/diagnose-car-data/SKILL.md`.

```
Quiero que Open Car Project muestre <puertas / presión de las llantas / direccionales / ...> de mi auto.
Auto: <marca, modelo, año, motor, automático o manual, país donde se vendió>
Adaptador: <marca, modelo, su nombre de Bluetooth>   Estéreo: <marca, modelo, versión de Android>
¿La pantalla del auto o la del estéreo ya lo muestra? <sí, dónde / no>
Usa la skill map-car-signal. Pregúntame lo que falte, investiga mi modelo y guíame un paso a la vez.
Solo lecturas, nunca otra cosa. No hagas push ni abras un PR sin preguntarme.
```

No le des tu VIN, tus placas ni tu ubicación: no los necesita.

## Qué va a pasar

1. **Investigación**: busca lo que hay publicado sobre tu modelo. Son pistas, no hechos.
2. **Búsqueda**: revisa primero el estéreo, luego los datos estándar del auto y después los del fabricante.
3. **Captura**: graba sin que nadie toque nada, luego te pide mover un control varias veces y repetirlo todo más tarde. Lo que
   sigue a tu mano todas las veces es la señal.
4. **Código y pruebas**: un decodificador pequeño, probado con las respuestas reales de tu auto.
5. **Comprobación en el auto**: comparas la pantalla con el tablero, con el auto estacionado.

Puede terminar en **"no encontrado"**. Es un resultado útil: algunos datos no están en ese conector, o necesitan un acceso que
este proyecto no usa. Por ejemplo, los autos con monitoreo indirecto de llantas no tienen presiones que leer.

## Si algo falla

Di: *"Usa la skill diagnose-car-data: no aparecen las RPM"* (o llegan tarde, están congeladas o son incorrectas). Revisa la
conexión, el adaptador, las respuestas del auto y los retrasos, en ese orden.

## Compártelo

Abre un PR hacia `develop` ([CONTRIBUTING.es.md](../CONTRIBUTING.es.md)) o un issue, con:

- marca, modelo, año, motor, mercado, adaptador y estéreo;
- módulo, solicitud, byte y bit, y qué significa cada valor;
- qué posiciones probaste y cuántas veces; qué se vio en el auto y qué no.

Un decodificador con sus pruebas es bienvenido aunque todavía no esté conectado a la pantalla: hoy las direccionales y la
palanca de cambios son las de un solo auto, un Kia Sportage 2016. Los reportes de "no encontrado" también son bienvenidos.

Antes de compartir, quita de las capturas las direcciones Bluetooth, los números de serie, el VIN y la ubicación.

## Palabras

| | |
|---|---|
| **OBD2** | El conector y las solicitudes estándar que responde la mayoría de los autos con motor de combustión |
| **PID** | Un dato estándar: `010C` son las RPM |
| **UDS, DID** | Los datos del fabricante: solicitud `22` y un identificador de 4 dígitos |
| **Módulo** | Una de las computadoras del auto: motor, ABS, luces |
| **Caja CAN** | La pieza entre el auto y un estéreo que no es el de fábrica |

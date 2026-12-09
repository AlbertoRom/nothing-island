# Island · nothing-island

Una isla dinámica para Android con estética Nothing: píldora negra alrededor de la cámara frontal, tipografía de puntos (Doto) y detalles en rojo.

## Qué muestra

| Situación | Isla compacta | Al tocarla |
|---|---|---|
| Música | Carátula + ecualizador de puntos | Carátula, título, barra de progreso de puntos y controles ⏮ ⏯ ⏭ |
| Notificación | Aparece desplegada 5 s con icono, título y texto | Abre la app |
| Carga | Rayo, 5 puntos de batería y % durante 4 s | Se cierra |
| Llamada | Punto rojo latiendo + duración | Nombre, duración y botones de la llamada (colgar, etc.) |
| Llamada entrante | Se despliega sola con *Responder* / *Rechazar* | — |
| Temporizador, cronómetro, grabación… | Icono + tiempo | Título, tiempo grande y sus botones (pausa, +1 min…) |

Gestos: **toca** para desplegar, **mantén pulsado** también despliega, **desliza hacia arriba** para cerrar, toca fuera para plegarla.

Prioridad: llamada entrante > aviso (notificación/carga) > llamada en curso > temporizador > música.

## Compilar

El repo trae un workflow de GitHub Actions que compila el APK en cada push.

```bash
cd nothing-island
git init -b main
git add .
git commit -m "Primera versión de Island"
git remote add origin https://github.com/AlbertoRom/nothing-island.git
git push -u origin main
```

(Crea antes el repo vacío `nothing-island` en GitHub.) Luego en **Actions → Build APK → último run → Artifacts** descarga `nothing-island-apk`, descomprime e instala el `.apk` en el móvil.

También puedes abrir la carpeta con Android Studio y darle a ▶.

El APK se firma siempre con `app/debug.keystore`, así que las versiones nuevas se instalan encima de las anteriores.

## Primera vez en el móvil

1. Abre **Island**.
2. **Accesibilidad → Conceder**: activa *Island*. Sirve para dibujar la isla por encima de la barra de estado (no lee la pantalla).
3. **Acceso a notificaciones → Conceder**: activa *Island*.
4. Si Android dice **«Ajuste restringido»** (pasa con APKs instalados a mano): *Abrir info de la app* → ⋮ arriba a la derecha → *Permitir ajustes restringidos*, y repite el paso.
5. Pulsa **Probar la isla**. Si no queda centrada sobre la cámara, ajusta los deslizadores de *Posición*: la isla se enseña mientras los mueves.

## Cómo está hecha

- `IslandAccessibilityService`: crea una ventana `TYPE_ACCESSIBILITY_OVERLAY` (queda encima de la barra de estado y se puede tocar) y avisa de la carga.
- `IslandListenerService`: lee sesiones multimedia, llamadas, notificaciones con cronómetro y notificaciones nuevas. Respeta *No molestar*, ignora las silenciosas y no enseña contenido con el móvil bloqueado.
- `IslandHub`: decide qué se muestra.
- `IslandController`: coloca la ventana usando el recorte de la cámara (`DisplayCutout`).
- `IslandView`: todo el dibujo y las animaciones, a mano en un `Canvas`.

Sin dependencias externas: solo el SDK de Android. minSdk 30, targetSdk 35.

## Límites conocidos

- La isla sigue visible con la cortina de notificaciones abierta.
- En horizontal se esconde.
- Las notificaciones también salen como aviso normal del sistema; si quieres solo la isla, desactiva los avisos emergentes en Ajustes → Notificaciones.
- Cada app publica la música y las llamadas a su manera: alguna puede no mostrar carátula o botones.

## Licencias

La fuente Doto está bajo SIL Open Font License 1.1 (ver `FONT_LICENSE_OFL.txt`).

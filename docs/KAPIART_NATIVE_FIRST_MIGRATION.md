# KapiArt Studio · transición a un modelo Android nativo y local

**Estado:** en desarrollo, primera base funcional.
**Rama de trabajo:** `feat/kapiart-native-first-foundation-001`.

## Objetivo del producto

KapiArt debe ser una aplicación Android que pueda instalarse, abrirse, crear proyectos, editar y guardar sin iniciar sesión ni depender de un servicio web.

- Sin cuentas, contraseñas, licencias, autenticación, API remota ni bloqueo por conexión.
- Los diseños, imágenes, miniaturas, preferencias e historial permanecen en el almacenamiento local de la aplicación, salvo que la persona exporte o comparta algo.
- La interfaz principal y el editor objetivo se construyen con Kotlin y Jetpack Compose.
- El editor web empaquetado se mantiene temporalmente como ruta de compatibilidad para no retirar herramientas antes de migrarlas. No será un requisito de funcionamiento del modelo final.
- No se elimina ni se reemplaza una herramienta antigua hasta que su equivalente nativo tenga pruebas funcionales y de regresión.

## Estado de partida confirmado

- El APK actual abre un editor HTML/CSS/JavaScript empaquetado en assets mediante Android WebView.
- Existe un editor alternativo Kotlin/Compose con un lienzo de dibujo, pincel, borrador, movimiento/transformación básica, capas y una persistencia de recuperación inicial.
- El editor Compose todavía no tiene paridad con las herramientas del editor completo: importación y renderizado de imágenes, tipografía editable, máscaras, selección avanzada, ajustes, biblioteca de diseños, multipágina, historial integral y exportación completa siguen siendo trabajo pendiente.
- El repositorio web contiene la implementación funcional más amplia. Se conserva como referencia y compatibilidad durante la migración.

## Primera etapa implementada en esta rama

1. La aplicación abre una biblioteca nativa de proyectos, sin construir un WebView al inicio.
2. Permite crear lienzos con dimensiones validadas (hasta 8192 px por lado y 40 MP por documento).
3. Los proyectos se guardan en archivos JSON individuales dentro del directorio privado de la aplicación, con escritura atómica.
4. La biblioteca permite listar, abrir, duplicar y borrar proyectos locales.
5. La persistencia conserva capas, transformaciones, trazos, contenido tipado y metadatos del documento dentro del modelo actual.
6. El editor completo existente queda disponible mediante una acción explícita de compatibilidad mientras las herramientas se migran.
7. Se incorpora una pantalla nativa de diagnóstico de pantalla y tacto, accesible desde la biblioteca y el editor.
8. El diagnóstico muestra resolución, densidad, frecuencia informada y umbrales de gesto que Android expone a la aplicación; permite medir nueve objetivos táctiles y observar multitáctil.
9. Los perfiles Precisión, Equilibrado y Rápido se guardan localmente; sus ajustes modifican la estabilización del pincel, la respuesta del zoom y el tamaño de los controles del editor nativo.

## Arquitectura objetivo

- `app/ui`: pantallas Compose, navegación y controles táctiles.
- `app/document`: modelo de documento neutral respecto de la interfaz.
- `app/editor`: comandos, herramientas, selección, transformaciones e historial.
- `app/persistence`: biblioteca local, formato de proyecto, recuperación y miniaturas.
- `app/importexport`: SAF, lectura de URI, importación, renderizado y exportadores.
- Procesamiento de imágenes local, sin APIs externas ni IA remota.

## Orden de migración

1. **Biblioteca y documento local:** proyectos, guardado atómico, recuperación, límites y migraciones de formato.
2. **Lienzo y renderizador:** coordenadas del documento, zoom/pan, capas, composición y rendimiento.
3. **Herramientas esenciales:** pincel, borrador, transformaciones, selección, alineación e historial basado en comandos/deltas.
4. **Contenido:** importación PNG/JPEG/WebP y renderizado de imágenes en capas ya iniciados; completar migración de activos entre proyectos, texto editable, formas, gestión de memoria y exportación.
5. **Edición avanzada:** máscaras, recolor, eliminación de fondo, ajustes no destructivos, plantillas y elementos.
6. **Bibliotecas y proyectos avanzados:** multipágina, favoritos, miniaturas, recuperación comparativa y exportación PDF/PNG/JPEG/WebP.
7. **Paridad y retirada del editor WebView:** solo tras pruebas de regresión, migración de proyectos y validación en dispositivo físico.

## Reglas de datos y seguridad operativa

- Nunca guardar un URI concedido temporalmente sin persistir su permiso o copiar el contenido a almacenamiento privado administrado por KapiArt.
- No guardar archivos binarios grandes como Base64 dentro de JSON de proyecto. El JSON guarda referencias estables a assets locales.
- Usar escritura atómica y conservar el archivo original ante un error de lectura o migración.
- No sobrescribir proyectos existentes al crear o duplicar.
- Los límites de tamaño deben ser explícitos y visibles; nunca borrar proyectos antiguos para hacer lugar.
- Las pruebas de CI, emulador y Chromium no equivalen a aceptación física en el Xiaomi `24116RACCG`.

## Criterio de finalización

KapiArt no se considera migrada cuando solo abre una pantalla Compose. La transición termina cuando las operaciones del editor completo tienen equivalentes nativos, abren proyectos existentes o migrados sin pérdida, funcionan offline y pasan pruebas de regresión y una verificación física separada.

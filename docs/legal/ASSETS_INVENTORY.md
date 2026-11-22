> **BORRADOR – requiere revisión legal por un abogado en Perú.**

# Inventario de Recursos Gráficos, Tipografías y Tratamiento de Marcas

Este documento cataloga de forma exhaustiva los 121 recursos visuales y tipográficos incluidos en el proyecto TOKE (`com.flabs.cobrate`), documentando su origen, herramienta de creación, uso en el código fuente y régimen legal aplicable conforme a las directrices de licenciamiento FSL-1.1-ALv2 y REUSE 3.3.

## 1. Resumen Ejecutivo del Inventario

| Grupo de Recursos | Cantidad | Herramienta / Origen | Términos Verificados | Clasificación Legal |
|---|---|---|---|---|
| **Tipografías** (`res/font/*.ttf`) | 14 | Tokotype / Plus Jakarta Sans | Sí | `LICENCIADO (SIL OFL 1.1)` |
| **Marcas de Terceros** (`res/drawable/ic_pago_*.webp`) | 4 | Bancos y billeteras peruanas | N/A | `MARCA DE TERCERO (fuera de licencia)` |
| **Logotipo TOKE** (`res/drawable/ic_toke_logo.webp`) | 1 | Generado con IA | No | `GENERADO CON IA (identidad titular)` |
| **Íconos de Launcher** (`res/mipmap-*/*.webp`, `.png`) | 11 | Exportación IA / Figma | No | `GENERADOS CON IA` |
| **Íconos de Interfaz** (`res/drawable-nodpi/*.webp`) | 91 | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |

## 2. Inventario Detallado de Activos

| Archivo | Categoría / Uso Principal | Origen Declarado | Herramienta | Términos Verificados | Estado Legal |
|---|---|---|---|---|---|
| `res/font/plus_jakarta_sans_bold.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_bold_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_extra_bold.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_extra_bold_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_extra_light.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_extra_light_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_light.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_light_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_medium.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_medium_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_regular.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_semi_bold.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/font/plus_jakarta_sans_semi_bold_italic.ttf` | Estilos tipográficos en Type.kt y temas Compose | Upstream Tokotype | N/A (Tipografía abierta) | Sí | `LICENCIADO (SIL OFL 1.1)` |
| `res/drawable/ic_pago_bcp.webp` | Componente `IconoMetodoPago.kt` (C10) | Banco / Billetera correspondiente | Vector oficial tercero | N/A | `MARCA DE TERCERO (fuera de licencia)` |
| `res/drawable/ic_pago_interbank.webp` | Componente `IconoMetodoPago.kt` (C10) | Banco / Billetera correspondiente | Vector oficial tercero | N/A | `MARCA DE TERCERO (fuera de licencia)` |
| `res/drawable/ic_pago_plin.webp` | Componente `IconoMetodoPago.kt` (C10) | Banco / Billetera correspondiente | Vector oficial tercero | N/A | `MARCA DE TERCERO (fuera de licencia)` |
| `res/drawable/ic_pago_yape.webp` | Componente `IconoMetodoPago.kt` (C10) | Banco / Billetera correspondiente | Vector oficial tercero | N/A | `MARCA DE TERCERO (fuera de licencia)` |
| `res/drawable/ic_toke_logo.webp` | Identidad visual / Splash / Login | Generado con IA | Herramienta de IA | No | `GENERADO CON IA (identidad titular)` |
| `res/mipmap-hdpi/ic_launcher.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-hdpi/ic_launcher_round.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-mdpi/ic_launcher.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-mdpi/ic_launcher_round.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-xhdpi/ic_launcher.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-xhdpi/ic_launcher_round.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-xxhdpi/ic_launcher.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-xxhdpi/ic_launcher_round.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-xxxhdpi/ic_launcher.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/mipmap-xxxhdpi/ic_launcher_round.webp` | Ícono de inicio en launcher del sistema | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `app/src/main/ic_launcher-playstore.png` | Arte de alta resolución para tienda/distribución | Generado con IA / Figma | Herramienta de IA | No | `GENERADO CON IA` |
| `res/drawable-nodpi/ic_acceso_pausado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_advertencia.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_auto.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_ayuda.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_bateria_cargando.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_billetera.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_billetera_verde.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_bloqueado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_buscar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_caja_registradora.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_calendario.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_camara.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_camiseta.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_campana.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_campana_alerta.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_campana_alerta_ambar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_canasta.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_canasta_ambar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_candado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_candado_abierto.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_carrito.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_celular.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_cerrar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_cerrar_sesion.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_check.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_check_verde.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_chevron_derecha.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_compartir.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_copiar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_correo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_correo_enviado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_editar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_efectivo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_equipo_blanco.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_escudo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_escudo_candado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_escudo_verificado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_filtros.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_flecha_adelante.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_flecha_atras.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_hamburguesa.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_herramienta.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_intercambiar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_limpiar_campo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_llave.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_maletin.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_mas.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_mensaje_sms.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_menu_vertical.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_mis_qrs.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_nav_equipo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_nav_inicio.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_nav_mas.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_nav_operaciones.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_nav_recibir.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_papelera.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_pausa.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_perfil_avatar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_persona.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_persona_agregar_blanca.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_radio_marcado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_radio_vacio.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_rayo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_rayo_ambar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_rayo_relleno.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_recibo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_reloj_pendiente.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_reportes.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_restablecer_contrasena.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_salud.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_sincronizar.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_soporte.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_splash_logo_verde.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_stat_toke.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_sync_error.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_sync_ok.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_tarjeta.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_telefono.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_tienda.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_tienda_blanca.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_tienda_oscura.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_tienda_relleno.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_ui_chevron_down.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_ui_clock.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_ui_offline.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_ui_person_add.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_ui_qr.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_verificado.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_verificado_contorno.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_volumen_alto.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |
| `res/drawable-nodpi/ic_wifi_activo.webp` | Iconografía funcional UI | Google Stitch $\rightarrow$ SVG Figma $\rightarrow$ WebP | Google Stitch | No | `GENERADOS CON IA – verificar herramienta, términos y similitud` |

---

## 3. Tratamiento de Marcas de Terceros

Los archivos `ic_pago_yape.webp`, `ic_pago_plin.webp`, `ic_pago_bcp.webp` y `ic_pago_interbank.webp` corresponden a marcas registradas de sus respectivos titulares bancarios en Perú. Se mantienen en el código sin modificar para garantizar la interoperabilidad y el reconocimiento visual inmediato por parte de los comercios.

### Alternativa Propuesta para el Repositorio Público (Sin Ejecutar):

En caso de que una revisión legal recomiende retirar los isotipos comerciales del repositorio público, se propone implementar un switch temático o de recursos:

1. **Modo Genérico**: Reemplazar los drawables por íconos neutrales vectoriales (ej. silueta de billetera digital con texto o inicial, o glifos de banco estándar).

2. **Inyección en Build / Release**: Proveer los logos comerciales exclusivamente durante el empaquetado del APK de distribución oficial vía *flavor* o repositorio privado de releases.


## 4. Auditoría de Cadenas de Texto y Nombres de Marcas en el Código

- Se revisaron todas las referencias a nombres de billeteras y bancos en `app/src/main/`.

- **Resultado**: No existen frases que sugieran afiliación, sociedad, patrocinio o respaldo oficial (cero coincidencias con términos de riesgo como *oficial*, *en alianza con*, *respaldado por*).

- Las apariciones en `strings.xml` (`empezar_texto_dueno` y `home_yape_plin_bancos`) y en el enrutador `AppsDePagoConfiables.kt` son estrictamente nominativas para indicar compatibilidad operativa.


## 5. Auditoría de Fuente Tipográfica (Plus Jakarta Sans)

- **Verificación Upstream**: El archivo `LICENSES/OFL-1.1-PlusJakartaSans.txt` coincide con la versión oficial upstream de Tokotype (Copyright 2020 The Plus Jakarta Sans Project Authors).

- **Discrepancia detectada en Web**: En la página `web/licencias.html` (línea 53) se indicaba `© Tokotype Project Authors`. La formulación legal precisa upstream es `The Plus Jakarta Sans Project Authors`. Se actualizará en la Fase 6.


## 6. Propuesta de Migración a Íconos con Licencia Verificable (Sin Ejecutar)

Para suprimir la contingencia legal por derechos de autor sobre outputs de IA en los 91 íconos de UI, se propone migrar a un conjunto con licencia permisiva formalmente auditada:

### A. Opción Recomendada: Lucide Icons

- **Licencia**: ISC License (aprobada por OSI, compatible con FSL y Apache-2.0).

- **Repositorio oficial**: `https://github.com/lucide-icons/lucide`.

- **Texto de licencia**: Disponible formalmente en `https://github.com/lucide-icons/lucide/blob/main/LICENSE`.

- **Ventajas**: Formato SVG modular convertible 1:1 a `VectorDrawable` XML de Android; rejilla estándar de 24x24 px con trazo idéntico al diseño actual de TOKE.

### B. Alternativas Evaluadas:

- **Tabler Icons**: Licencia MIT (`https://github.com/tabler/tabler-icons/blob/master/LICENSE`).

- **Google Material Symbols**: Licencia Apache-2.0 (`https://github.com/google/material-design-icons/blob/master/LICENSE`).

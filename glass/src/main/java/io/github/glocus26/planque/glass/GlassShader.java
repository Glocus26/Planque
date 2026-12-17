package io.github.glocus26.planque.glass;

/**
 * Shader AGSL du verre (Android 13+).
 *
 * Réfraction en biseau circulaire et dispersion dans les coins adaptées de
 * Kyant0/AndroidLiquidGlass (Apache 2.0, voir le fichier NOTICE du module).
 */
final class GlassShader {

    private GlassShader() {}

    static final String SOURCE =
            "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float radius;\n" +
            "uniform float height;\n" +       // largeur du biseau (px)
            "uniform float amount;\n" +       // déplacement max au bord (px)
            "uniform float chroma;\n" +
            "uniform float saturation;\n" +
            "uniform float4 tint;\n" +
            "uniform float rimWidth;\n" +
            "uniform float rimWhite;\n" +     // 0 : reflet couleur du fond ; 1 : reflet blanc
            "uniform float shine;\n" +
            "uniform float relief;\n" +       // 1 : panneau épais ; 0 : bouton lisse
            "float sdRR(float2 c, float2 hs, float r) {\n" +
            "  float2 q = abs(c) - (hs - float2(r));\n" +
            "  return length(max(q, 0.0)) - r + min(max(q.x, q.y), 0.0);\n" +
            "}\n" +
            "float2 gradRR(float2 c, float2 hs, float r) {\n" +
            "  float2 q = abs(c) - (hs - float2(r));\n" +
            "  if (q.x >= 0.0 || q.y >= 0.0) { return sign(c) * normalize(max(q, 0.0) + float2(0.0001)); }\n" +
            "  float gx = step(q.y, q.x);\n" +
            "  return sign(c) * float2(gx, 1.0 - gx);\n" +
            "}\n" +
            "float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }\n" +
            "float4 lire(float2 p) { return content.eval(clamp(p, float2(0.5), size - float2(0.5))); }\n" +
            "half4 main(float2 coord) {\n" +
            "  float2 hs = size * 0.5;\n" +
            "  float2 c = coord - hs;\n" +
            "  float sd = sdRR(c, hs, radius);\n" +
            "  float inside = max(-sd, 0.0);\n" +
            "  float gr = min(radius * 1.5, min(hs.x, hs.y));\n" +
            "  float2 n = gradRR(c, hs, gr);\n" +
            "  float3 col;\n" +
            "  float bord = 0.0;\n" +
            "  if (inside >= height) {\n" +
            "    col = lire(coord).rgb;\n" +
            "  } else {\n" +
            "    float x = clamp(1.0 - inside / height, 0.0, 1.0);\n" +
            "    bord = x;\n" +
            "    float d = circleMap(x) * amount;\n" +
            "    float2 g = normalize(n + 0.35 * normalize(c + float2(0.0001)));\n" +
            "    float2 rc = coord - d * g;\n" +            // rayons tirés vers l'intérieur
            "    float disp = chroma * (c.x * c.y) / (hs.x * hs.y);\n" +
            "    float2 dc = d * g * disp;\n" +
            "    col = float3(lire(rc + dc).r, lire(rc).g, lire(rc - dc).b);\n" +
            "  }\n" +
            "  float l = dot(col, float3(0.2126, 0.7152, 0.0722));\n" +
            "  col = mix(float3(l), col, saturation);\n" +
            "  col = mix(col, tint.rgb, tint.a);\n" +
            // Épaisseur : le bord capte la lumière du fond (multiplicatif, donc coloré).
            "  col *= 1.0 + bord * bord * 0.22 * shine * relief;\n" +
            // Volume : le biseau tourné à l'opposé de la lumière (bas-droite) s'assombrit un peu
            // (idée vue dans PixelLauncherEnhanced, réécrite ici).
            "  float ombre = clamp(dot(n, float2(0.51, 0.86)), 0.0, 1.0);\n" +
            "  col *= 1.0 - bord * bord * 0.16 * ombre * shine * relief;\n" +
            // Reflet : fort là où le bord fait face à la lumière (45°) et à l'opposé.
            "  float rim = 1.0 - smoothstep(0.0, rimWidth, inside);\n" +
            "  float face = pow(abs(dot(n, float2(0.7071, 0.7071))), 1.4);\n" +
            "  float3 fond = lire(coord - n * (rimWidth * 3.0)).rgb;\n" +
            "  float3 eclat = mix(clamp(fond * 2.2 + float3(0.06), 0.0, 1.0), float3(1.0), rimWhite);\n" +
            "  float3 epais = mix(col, eclat, rim * (0.18 + 0.82 * face) * 0.9 * shine);\n" +
            // Bouton : un volume marqué ferait « gonflé ». Un dégradé à peine visible et un fin
            // liseré éclairé par le haut suffisent.
            "  float3 lisse = col + float3(0.05 * (0.5 - coord.y / size.y));\n" +
            "  lisse += float3(rim * (0.07 + 0.17 * clamp(-n.y, 0.0, 1.0)));\n" +
            "  col = mix(lisse, epais, relief);\n" +
            // Le verre arrondit lui-même ses coins : un fond de vue n'est pas découpé.
            "  float dedans = clamp(0.5 - sd, 0.0, 1.0);\n" +
            "  return half4(half3(clamp(col, 0.0, 1.0)) * dedans, dedans);\n" +
            "}\n";
}

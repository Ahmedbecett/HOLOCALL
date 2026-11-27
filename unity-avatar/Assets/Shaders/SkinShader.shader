Shader "HOLOCALL/Skin"
{
    Properties
    {
        _MainTex ("Albedo (RGB)", 2D) = "white" {}
        _BumpMap ("Normal Map", 2D) = "bump" {}
        _SubsurfaceColor ("Subsurface Color", Color) = (1, 0.8, 0.7, 1)
        _SubsurfacePower ("Subsurface Power", Range(0.1, 3.0)) = 1.25
        _SkinRoughness ("Skin Roughness", Range(0.0, 1.0)) = 0.4
        _SkinMetallic ("Skin Metallic", Range(0.0, 1.0)) = 0.0
        _SpecularStrength ("Specular Strength", Range(0.0, 1.0)) = 0.5
    }

    SubShader
    {
        Tags { "RenderType"="Opaque" "Queue"="Geometry" }
        LOD 200

        CGPROGRAM
        #pragma surface surf Standard fullforwardshadows
        #pragma target 3.0

        sampler2D _MainTex;
        sampler2D _BumpMap;

        struct Input
        {
            float2 uv_MainTex;
            float2 uv_BumpMap;
            float3 worldNormal;
            float3 viewDir;
        };

        fixed4 _SubsurfaceColor;
        half _SubsurfacePower;
        half _SkinRoughness;
        half _SkinMetallic;
        half _SpecularStrength;

        void surf (Input IN, inout SurfaceOutputStandard o)
        {
            fixed4 c = tex2D (_MainTex, IN.uv_MainTex);

            // Subsurface scattering approximation
            half ndotl = saturate(dot(IN.worldNormal, _WorldSpaceLightPos0.xyz));
            half3 subsurface = _SubsurfaceColor.rgb * pow(ndotl, _SubsurfacePower) * 0.5;

            o.Albedo = c.rgb + subsurface;
            o.Normal = UnpackNormal(tex2D(_BumpMap, IN.uv_BumpMap));
            o.Metallic = _SkinMetallic;
            o.Smoothness = 1.0 - _SkinRoughness;
            o.Alpha = c.a;
        }
        ENDCG
    }

    FallBack "Standard"
}

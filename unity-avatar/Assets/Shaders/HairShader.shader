Shader "HOLOCALL/Hair"
{
    Properties
    {
        _MainTex ("Hair Texture", 2D) = "white" {}
        _HairColor ("Hair Color", Color) = (0.2, 0.15, 0.1, 1)
        _SpecularColor ("Specular Color", Color) = (1, 0.9, 0.8, 1)
        _SpecularPower ("Specular Power", Range(1, 100)) = 20
        _Anisotropy ("Anisotropy", Range(-1, 1)) = 0.5
        _BumpMap ("Normal Map", 2D) = "bump" {}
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

        fixed4 _HairColor;
        fixed4 _SpecularColor;
        half _SpecularPower;
        half _Anisotropy;

        void surf (Input IN, inout SurfaceOutputStandard o)
        {
            fixed4 c = tex2D(_MainTex, IN.uv_MainTex);
            fixed3 hairColor = c.rgb * _HairColor.rgb;

            // Anisotropic specular for hair
            half3 tangent = normalize(cross(IN.worldNormal, float3(0, 1, 0)));
            half3 h = normalize(_WorldSpaceLightPos0.xyz + IN.viewDir);
            half th = dot(tangent, h);
            half spec = pow(1.0 - th * th, _SpecularPower);

            o.Albedo = hairColor;
            o.Emission = _SpecularColor.rgb * spec * _SpecularPower * 0.1;
            o.Normal = UnpackNormal(tex2D(_BumpMap, IN.uv_BumpMap));
            o.Metallic = 0.0;
            o.Smoothness = 0.3;
            o.Alpha = c.a;
        }
        ENDCG
    }

    FallBack "Standard"
}

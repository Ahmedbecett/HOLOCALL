Shader "HOLOCALL/Eye"
{
    Properties
    {
        _IrisTex ("Iris Texture", 2D) = "white" {}
        _ScleraColor ("Sclera Color", Color) = (0.95, 0.95, 0.95, 1)
        _IrisColor ("Iris Color", Color) = (0.3, 0.2, 0.1, 1)
        _PupilSize ("Pupil Size", Range(0.1, 0.8)) = 0.3
        _SpecularPower ("Specular Power", Range(10, 200)) = 100
    }

    SubShader
    {
        Tags { "RenderType"="Opaque" "Queue"="Geometry" }
        LOD 200

        CGPROGRAM
        #pragma surface surf Standard fullforwardshadows
        #pragma target 3.0

        sampler2D _IrisTex;

        struct Input
        {
            float2 uv_IrisTex;
            float3 worldNormal;
            float3 viewDir;
        };

        fixed4 _ScleraColor;
        fixed4 _IrisColor;
        half _PupilSize;
        half _SpecularPower;

        void surf (Input IN, inout SurfaceOutputStandard o)
        {
            fixed3 iris = tex2D(_IrisTex, IN.uv_IrisTex).rgb * _IrisColor.rgb;
            fixed3 sclera = _ScleraColor.rgb;

            // Mix iris and sclera based on UV position
            float2 center = IN.uv_IrisTex - 0.5;
            float dist = length(center);
            fixed3 eyeColor = lerp(iris, sclera, smoothstep(_PupilSize * 0.5, _PupilSize * 1.5, dist));

            // Pupil
            fixed3 pupilColor = fixed3(0.02, 0.02, 0.02);
            eyeColor = lerp(eyeColor, pupilColor, smoothstep(_PupilSize * 0.9, _PupilSize, dist));

            o.Albedo = eyeColor;
            o.Metallic = 0.0;
            o.Smoothness = 0.95;
            o.Alpha = 1.0;
        }
        ENDCG
    }

    FallBack "Standard"
}

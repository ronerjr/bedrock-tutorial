import com.bedrock.core.BedrockJson;
import java.util.List;
import java.util.Map;

/**
 * Lab 02: ida e volta do BedrockJson.
 *
 * Para cada entrada, faz texto -> valor (fromJson) -> texto (toJson) -> valor de novo, e compara.
 * Se o segundo valor for diferente do primeiro, a entrada não sobrevive à ida e volta.
 *
 * Atenção: "OK" só diz que os dois valores Java são iguais. Ele não diz que o texto de saída é igual
 * ao de entrada. Compare a coluna "saida" com a entrada, principalmente nos números grandes.
 */
public class JsonRoundTrip {

    public static void main(String[] args) {
        List<String> entradas = List.of(
                "{\"a\":1}",
                "{\"a\":1.5}",
                "{\"a\":\"texto com \\\"aspas\\\" e \\\\barra\"}",
                "{\"a\":\"quebra\\nlinha e tab\\t\"}",
                "{\"a\":\"acento aé e emoji \\uD83D\\uDE00\"}",
                "{\"a\":\"controle \\u0001\"}",
                "{\"a\":9223372036854775807}",
                "{\"a\":9223372036854775808}",
                "{\"a\":-0}",
                "{\"a\":\"surrogate isolado \\uD83D\"}",
                "{\"a\":[1,2,[3,[4]]],\"b\":{\"c\":null,\"d\":true}}",
                "[]",
                "{}",
                "\"so-uma-string\"",
                "42"
        );

        int ok = 0, falhou = 0;
        for (String entrada : entradas) {
            try {
                Object valor1 = BedrockJson.fromJson(entrada, Object.class);
                String saida = BedrockJson.toJson(valor1);
                Object valor2 = BedrockJson.fromJson(saida, Object.class);
                boolean igual = valor1 == null ? valor2 == null : valor1.equals(valor2);
                if (igual) {
                    ok++;
                    System.out.println("OK      " + entrada);
                    System.out.println("        tipo=" + tipo(valor1) + "  saida=" + saida);
                } else {
                    falhou++;
                    System.out.println("DIFERE  " + entrada);
                    System.out.println("        valor1 = " + valor1 + " (" + tipo(valor1) + ")");
                    System.out.println("        saida  = " + saida);
                    System.out.println("        valor2 = " + valor2 + " (" + tipo(valor2) + ")");
                }
            } catch (RuntimeException e) {
                falhou++;
                System.out.println("ERRO    " + entrada + " -> " + e.getClass().getSimpleName());
            }
        }
        System.out.println();
        System.out.println("ok=" + ok + " falhou=" + falhou);
    }

    private static String tipo(Object o) {
        return o == null ? "null" : o.getClass().getSimpleName();
    }
}

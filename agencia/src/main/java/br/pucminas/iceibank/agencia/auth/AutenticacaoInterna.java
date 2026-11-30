package br.pucminas.iceibank.agencia.auth;

import java.io.IOException;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import br.pucminas.iceibank.agencia.config.AgenciaProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Classe criada pela IA para exigir o token interno nas rotas que so outras agencias chamam.

/**
 * Protege as rotas que so outras agencias deveriam chamar. Equivalente ao
 * autenticacaoInterna.js do roteiro; as rotas protegidas estao em
 * RotasInternasConfig.
 */
@Component
public class AutenticacaoInterna implements HandlerInterceptor {

    public static final String CABECALHO = "x-token-interno";

    private final AgenciaProperties agenciaProperties;

    public AutenticacaoInterna(AgenciaProperties agenciaProperties) {
        this.agenciaProperties = agenciaProperties;
    }

    @Override
    public boolean preHandle(HttpServletRequest requisicao, HttpServletResponse resposta, Object handler)
            throws IOException {
        if (agenciaProperties.getTokenInterno().equals(requisicao.getHeader(CABECALHO))) {
            return true;
        }
        resposta.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        resposta.setCharacterEncoding("UTF-8");
        resposta.setContentType("application/json");
        resposta.getWriter().write("{\"erro\":\"Token interno ausente ou inválido.\"}");
        return false;
    }
}

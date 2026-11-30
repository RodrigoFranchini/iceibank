package br.pucminas.iceibank.agencia.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import br.pucminas.iceibank.agencia.auth.AutenticacaoInterna;

// Classe criada pela IA para definir quais rotas exigem o token interno.

/**
 * Rotas do Bully e do 2PC so aceitam chamadas com o token interno. O
 * GET /bully/lider continua publico: o app Flutter consulta essa rota.
 */
@Configuration
public class RotasInternasConfig implements WebMvcConfigurer {

    private final AutenticacaoInterna autenticacaoInterna;

    public RotasInternasConfig(AutenticacaoInterna autenticacaoInterna) {
        this.autenticacaoInterna = autenticacaoInterna;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(autenticacaoInterna)
                .addPathPatterns("/bully/**", "/2pc/**")
                .excludePathPatterns("/bully/lider");
    }
}

package com.securedoc.platform.api.upload;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.Objects;
import java.util.Set;

/**
 * R27-C2b: gives an upload endpoint its {@link StreamedUpload} parameter. The body is read here, before the endpoint's
 * own method (and its transaction) starts, so no database connection is held while a client sends, and after the
 * sign-in and capability checks (interceptors run first). The upload is closed when the request ends, also when the
 * endpoint never ran; an endpoint closes it itself as soon as it is done.
 */
public final class StreamedUploadArgumentResolver implements HandlerMethodArgumentResolver {

    private final long maxFileBytes;
    private final long maxRequestBytes;

    public StreamedUploadArgumentResolver(DataSize maxFileSize, DataSize maxRequestSize) {
        this.maxFileBytes = Objects.requireNonNull(maxFileSize).toBytes();
        this.maxRequestBytes = Objects.requireNonNull(maxRequestSize).toBytes();
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == StreamedUpload.class;
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) throws Exception {
        HttpServletRequest request = Objects.requireNonNull(webRequest.getNativeRequest(HttpServletRequest.class));
        // Refused before anything is read when the upload could not be closed at the request's end (A's look note 2).
        RequestAttributes attributes = Objects.requireNonNull(RequestContextHolder.getRequestAttributes(),
                "an upload is read only inside a request");
        StreamedUpload upload = StreamedUpload.read(request, maxFileBytes, maxRequestBytes, Set.of(StreamedUpload.PASSWORD));
        attributes.registerDestructionCallback(StreamedUpload.class.getName(), upload::close,
                RequestAttributes.SCOPE_REQUEST);
        return upload;
    }
}

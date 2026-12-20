FROM alpine:3.24@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf
RUN apk upgrade --no-cache && apk add --no-cache nginx
COPY --chmod=0644 nginx.conf /etc/nginx/nginx.conf
USER nginx
ENTRYPOINT ["nginx", "-e", "/dev/stderr", "-g", "daemon off;"]

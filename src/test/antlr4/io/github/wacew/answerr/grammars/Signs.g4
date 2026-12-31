grammar Signs;

start
    : expression EOF
    ;

expression
    : sign term (('+' | '-') term)*
    ;

sign
    : '-'?
    ;

term
    : factor ('*' factor)*
    ;

factor
    : NAME
    | '(' expression ')'
    | '!' '(' expression ')'
    ;

NAME
    : [a-z]+
    ;

WS
    : ' '+ -> skip
    ;

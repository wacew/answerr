grammar Signs;

start
    : expression EOF
    ;

expression
    : '-'? term (('+' | '-') term)*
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

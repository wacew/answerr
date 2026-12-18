grammar Conflict;

start
    : 'p' s 'y' 'z' EOF
    | 'r' s 'y' 'y' 'z' EOF
    ;

s
    : 'x' 'y'?
    | 'x'
    ;

WS
    : ' '+ -> skip
    ;

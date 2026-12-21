import 'package:flutter/material.dart';

void main() => runApp(const SampleFixtureApp());

class SampleFixtureApp extends StatelessWidget {
  const SampleFixtureApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      routes: {
        '/': (_) => const HomePage(),
        '/detail': (_) => const DetailPage(),
      },
    );
  }
}

class HomePage extends StatelessWidget {
  const HomePage({super.key});
  @override
  Widget build(BuildContext context) => const Scaffold(body: Center(child: Text('Fixture Home')));
}

class DetailPage extends StatelessWidget {
  const DetailPage({super.key});
  @override
  Widget build(BuildContext context) => const Scaffold(body: Center(child: Text('Fixture Detail')));
}

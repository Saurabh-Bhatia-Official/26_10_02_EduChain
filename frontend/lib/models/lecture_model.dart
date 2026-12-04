class LectureModel {
  final String id;
  final String title;
  final String courseCode;
  final String courseName;
  final String date;
  final String time;
  final String room;
  final String status; // 'Scheduled', 'In Progress', 'Completed'
  final String topic;
  final String? materialsUrl;

  LectureModel({
    required this.id,
    required this.title,
    required this.courseCode,
    required this.courseName,
    required this.date,
    required this.time,
    required this.room,
    this.status = 'Scheduled',
    required this.topic,
    this.materialsUrl,
  });

  factory LectureModel.fromJson(Map<String, dynamic> json) {
    return LectureModel(
      id: json['id']?.toString() ?? '',
      title: json['title']?.toString() ?? '',
      courseCode: json['courseCode']?.toString() ?? '',
      courseName: json['courseName']?.toString() ?? '',
      date: json['classDate']?.toString() ?? json['date']?.toString() ?? '',
      time: json['time']?.toString() ?? '',
      room: json['room']?.toString() ?? '',
      status: json['status']?.toString() ?? 'Scheduled',
      topic: json['topic']?.toString() ?? json['subject']?.toString() ?? '',
      materialsUrl: json['materialsUrl']?.toString(),
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'title': title,
      'courseCode': courseCode,
      'courseName': courseName,
      'date': date,
      'time': time,
      'room': room,
      'status': status,
      'topic': topic,
      'materialsUrl': materialsUrl,
    };
  }
}

